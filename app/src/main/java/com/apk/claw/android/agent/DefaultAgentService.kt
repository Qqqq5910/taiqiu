package com.apk.claw.android.agent

import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.R
import com.apk.claw.android.agent.langchain.LangChain4jToolBridge
import com.apk.claw.android.agent.llm.LlmClient
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.agent.llm.LlmResponse
import com.apk.claw.android.agent.llm.StreamingListener
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.ToolRegistry
import com.apk.claw.android.tool.impl.GetScreenInfoTool
import com.apk.claw.android.core.ClawAppManager
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.PerfTracker
import com.apk.claw.android.utils.XLog
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dev.langchain4j.data.message.AiMessage
import dev.langchain4j.data.message.ChatMessage
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.ToolExecutionResultMessage
import dev.langchain4j.data.message.UserMessage
import dev.langchain4j.agent.tool.ToolExecutionRequest
import com.apk.claw.android.log.CallContext
import com.apk.claw.android.log.CallTracer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.LinkedList
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class DefaultAgentService : AgentService {

    companion object {
        private const val TAG = "AgentService"
        private val GSON = Gson()

        /** LLM API 调用失败时的最大重试次数 */
        private const val MAX_API_RETRIES = 3
        /** 死循环检测：滑动窗口大小 */
        private const val LOOP_DETECT_WINDOW = 4

        /** 是否将网络请求/响应原始数据输出到沙盒缓存文件，方便调试 */
        @JvmField
        var FILE_LOGGING_ENABLED = false
        @JvmField
        var FILE_LOGGING_CACHE_DIR: File? = null
    }

    private lateinit var config: AgentConfig
    private lateinit var llmClient: LlmClient
    private lateinit var toolSpecs: List<dev.langchain4j.agent.tool.ToolSpecification>
    private var executor: ExecutorService? = null
    private val running = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)

    /** 缓存：记录上次构建工具和提示词时的 App 状态哈希 */
    private var lastAppContextHash: Int = -1

    /** 当前任务的 runId，供外层 catch 在 finalizeTrace 未被调用时做清理 */
    @Volatile private var currentRunId: String? = null

    override fun initialize(config: AgentConfig) {
        this.config = config
        this.llmClient = LlmClientFactory.create(config)
        this.toolSpecs = LangChain4jToolBridge.buildToolSpecifications()
        this.executor = Executors.newSingleThreadExecutor()
    }

    override fun updateConfig(config: AgentConfig) {
        if (running.get()) {
            cancel()
            XLog.w(TAG, "Task was running during config update, cancelled")
        }
        executor?.shutdownNow()
        initialize(config)
    }

    override fun executeTask(userPrompt: String, metadata: Map<String, String>, callback: AgentCallback) {
        if (running.get()) {
            callback.onError(0, IllegalStateException("Agent is already running a task"), 0)
            return
        }

        running.set(true)
        cancelled.set(false)

        executor?.submit {
            try {
                runAgentLoop(userPrompt, metadata, callback)
            } catch (e: Exception) {
                if (cancelled.get()) {
                    val cancelMsg = ClawApplication.instance.getString(R.string.agent_task_cancel)
                    callback.onComplete(0, cancelMsg, 0, emptyList(), "CANCELLED")
                } else {
                    XLog.e(TAG, "Agent execution error", e)
                    // callTrace 为空：预检失败或意外异常时 finalizeTrace 未能执行
                    callback.onError(0, e, 0, emptyList())
                }
            } finally {
                running.set(false)
            }
        }
    }

    // ==================== 环境预检 ====================

    private fun preCheck(): String? {
        // Accessibility is now checked dynamically during tool execution or by RequestPublishConfirmTool.
        return null
    }

    // ==================== 设备上下文 ====================

    /**
     * 构建完整的系统提示词（基础 + 设备上下文 + 已遇见的 App 插件提示词）。
     */
    private fun buildFullSystemPrompt(basePrompt: String): String {
        val sb = StringBuilder(basePrompt)
        sb.append("\n\n").append(buildDeviceContext())
        
        ClawAppManager.getEncounteredPlugins().forEach { plugin ->
            sb.append("\n\n").append(plugin.appPrompt)
        }
        return sb.toString()
    }

    private fun buildDeviceContext(): String {
        val app = ClawApplication.instance
        val sb = StringBuilder()
        sb.append("\n\n## 设备信息\n")
        sb.append("- 品牌: ").append(Build.BRAND).append("\n")
        sb.append("- 型号: ").append(Build.MODEL).append("\n")
        sb.append("- Android 版本: ").append(Build.VERSION.RELEASE)
            .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")

        try {
            val wm = app
                .getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            sb.append("- 屏幕分辨率: ").append(dm.widthPixels).append("x").append(dm.heightPixels).append("\n")
        } catch (e: Exception) {
            XLog.w(TAG, "Failed to get display metrics", e)
        }

        sb.append("- 已注册工具数: ").append(ToolRegistry.getAllTools().size).append("\n")

        val appName = try {
            val appInfo = app.packageManager.getApplicationInfo(app.packageName, 0)
            app.packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) { "CoPaw" }
        sb.append("\n## 本应用信息\n")
        sb.append("- 应用名: ").append(appName).append("\n")
        sb.append("- 包名: ").append(app.packageName).append("\n")
        sb.append("- 当用户提到'自己/本应用/这个应用'时，指的就是上述应用\n")

        return sb.toString()
    }

    // ==================== LLM 调用（带重试） ====================

    private fun chatWithRetry(messages: List<ChatMessage>, callback: AgentCallback, iteration: Int): LlmResponse {
        PerfTracker.llmCallStart(iteration, messages.size, config.streaming)
        val callStart = System.currentTimeMillis()

        var lastException: Exception? = null
        for (attempt in 0 until MAX_API_RETRIES) {
            if (cancelled.get()) throw RuntimeException(ClawApplication.instance.getString(R.string.agent_task_cancelled))
            try {
                val response = if (config.streaming) {
                    var firstTokenLogged = false
                    val streamStart = System.currentTimeMillis()
                    llmClient.chatStreaming(messages, toolSpecs, object : StreamingListener {
                        override fun onPartialText(token: String) {
                            if (!firstTokenLogged) {
                                firstTokenLogged = true
                                PerfTracker.llmFirstToken(iteration, System.currentTimeMillis() - streamStart)
                            }
                            callback.onThinking(iteration, token)
                        }
                        override fun onComplete(response: LlmResponse) {}
                        override fun onError(error: Throwable) {}
                    })
                } else {
                    llmClient.chat(messages, toolSpecs)
                }
                val elapsed = System.currentTimeMillis() - callStart
                PerfTracker.llmCallEnd(
                    iteration, elapsed,
                    response.tokenUsage?.totalTokenCount(),
                    response.hasToolExecutionRequests(),
                    attempt + 1
                )
                return response
            } catch (e: Exception) {
                lastException = e
                val msg = e.message ?: ""
                // Token 耗尽或认证失败不重试
                if (msg.contains("401") || msg.contains("403") || msg.contains("insufficient")) {
                    throw e
                }
                val delay = (Math.pow(2.0, attempt.toDouble()) * 1000).toLong()
                PerfTracker.llmRetry(iteration, attempt + 1, delay, msg)
                XLog.w(TAG, "LLM API call failed (attempt ${attempt + 1}/$MAX_API_RETRIES), retrying in ${delay}ms: $msg")
                try {
                    Thread.sleep(delay)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw e
                }
            }
        }
        throw lastException!!
    }

    // ==================== 死循环检测 ====================

    private data class RoundFingerprint(val screenHash: Int, val toolCall: String)

    private fun isStuckInLoop(history: LinkedList<RoundFingerprint>): Boolean {
        if (history.size < LOOP_DETECT_WINDOW) return false
        val first = history.first()
        return history.all { it == first }
    }

    // ==================== 屏幕信息压缩 ====================

    private val screenInfoPlaceholder = "[屏幕信息已省略]"

    /**
     * 发送前压缩历史中的 get_screen_info 结果，节省 input token：
     * - 如果消息列表末尾的 ToolExecutionResultMessage 是 get_screen_info → 保留它，其余全部省略
     * - 否则 → 全部省略
     */
    private fun compressScreenInfoForSend(messages: MutableList<ChatMessage>) {
        // 找到最后一条 ToolExecutionResultMessage
        val lastToolMsg = messages.lastOrNull { it is ToolExecutionResultMessage } as? ToolExecutionResultMessage
        val keepLast = lastToolMsg != null && lastToolMsg.toolName() == "get_screen_info"

        for (i in messages.indices) {
            val msg = messages[i]
            if (msg is ToolExecutionResultMessage
                && msg.toolName() == "get_screen_info"
                && msg.text() != screenInfoPlaceholder
            ) {
                if (keepLast && msg === lastToolMsg) continue // 保留最新的那条
                messages[i] = ToolExecutionResultMessage.from(msg.id(), msg.toolName(), screenInfoPlaceholder)
            }
        }
    }

    // ==================== 主执行循环 ====================

    private fun runAgentLoop(userPrompt: String, metadata: Map<String, String>, callback: AgentCallback) {
        // 环境预检
        preCheck()?.let {
            callback.onError(0, RuntimeException(it), 0)
            return
        }

        // 任务计时 & 运行 ID
        val runId     = UUID.randomUUID().toString().replace("-", "")
        currentRunId  = runId
        val taskStart = System.currentTimeMillis()
        val createdAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        PerfTracker.taskStart(userPrompt)

        lastAppContextHash = -1 // 重置插件缓存哈希

        // 绑定 CallTracer 上下文（ThreadLocal，供本线程所有 record/track 使用）
        // try/finally 保证所有出口都 clear，避免 ThreadLocal 泄漏
        CallTracer.bind(CallContext(
            runId        = runId,
            userQuery    = userPrompt,
            channel      = metadata["channel"]       ?: "",
            feishuUserId = metadata["feishu_user_id"] ?: "",
            a2aId        = metadata["a2a_id"]        ?: "",
            sessionId    = metadata["session_id"]    ?: "",
            planId       = metadata["plan_id"]       ?: "",
        ))
        try {

        // 工具统计：toolName -> LongArray(totalMs, callCount)
        val toolStats = mutableMapOf<String, LongArray>()

        // 构建 System Prompt（原始 + 设备上下文）
        val fullSystemPrompt = config.systemPrompt + buildDeviceContext()

        val startTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

        // 获取初始页面状态（纯 XML 字符串）
        val initialPageState: String? = ClawAccessibilityService.getInstance()?.let {
            try { ClawAppManager.getSnapshot(it) } catch (_: Exception) { null }
        }

        var iterations = 0
        var totalTokens = 0
        val maxIterations = config.maxIterations

        val messages = mutableListOf<ChatMessage>()
        messages.add(SystemMessage.from(buildFullSystemPrompt(config.systemPrompt)))
        val initialMsg = buildString {
            append("当前时间：$startTime\n任务：$userPrompt")
            metadata["a2a_data_json"]?.takeIf { it.isNotBlank() }?.let { a2aDataJson ->
                append("\n\n【结构化任务数据】\n")
                append(a2aDataJson)
            }
            if (!initialPageState.isNullOrEmpty()) {
                append("\n\n【当前页面状态】\n")
                append(initialPageState)
            }
        }
        messages.add(UserMessage.from(initialMsg))

        val loopHistory = LinkedList<RoundFingerprint>()
        var lastScreenHash = 0

        while (iterations < maxIterations && !cancelled.get()) {
            iterations++
            callback.onLoopStart(iterations)

            // 动态更新工具和系统提示词（仅在发现新 App 或配置变更时触发，加速执行）
            val currentAppIds = ClawAppManager.getEncounteredPlugins().map { it.appId }
            val currentHash = (config.systemPrompt.hashCode() * 31) + currentAppIds.hashCode()
            
            if (currentHash != lastAppContextHash) {
                this.toolSpecs = LangChain4jToolBridge.buildToolSpecifications()
                messages[0] = SystemMessage.from(buildFullSystemPrompt(config.systemPrompt))
                lastAppContextHash = currentHash
            }

            val iterStart = System.currentTimeMillis()
            PerfTracker.iterStart(iterations)

            // 发送前压缩历史中的 get_screen_info，节省 token
            compressScreenInfoForSend(messages)

            // LLM 调用（带重试，trackLlm 同步记录本轮 token/reply/tool_calls）
            val llmResponse: LlmResponse
            try {
                val hasImg = messages.any { msg ->
                    msg is dev.langchain4j.data.message.UserMessage &&
                    msg.contents().any { it is dev.langchain4j.data.message.ImageContent }
                }
                llmResponse = CallTracer.trackLlm(
                    model         = config.modelName,
                    hasImageInput = hasImg,
                    messages      = messages,
                    iteration     = iterations,
                ) { chatWithRetry(messages, callback, iterations) }
            } catch (e: Exception) {
                XLog.e(TAG, "LLM API call failed after retries", e)
                val taskElapsed = System.currentTimeMillis() - taskStart
                PerfTracker.taskEnd("LLM_ERROR", iterations, totalTokens, taskElapsed, toolStats)
                val callTrace = CallTracer.finalizeTrace(runId, "ERROR", e.message)
                callback.onError(iterations, RuntimeException(ClawApplication.instance.getString(R.string.agent_api_call_failed, e.message)), totalTokens, callTrace)
                return
            }

            // 累加 token 用量
            val tokensThisRound = llmResponse.tokenUsage?.totalTokenCount() ?: 0
            totalTokens += tokensThisRound

            // 将 AI 消息添加到历史（需要构造 AiMessage）
            val aiMessage = if (llmResponse.hasToolExecutionRequests()) {
                if (llmResponse.text.isNullOrEmpty()) {
                    AiMessage.from(llmResponse.toolExecutionRequests)
                } else {
                    AiMessage.from(llmResponse.text, llmResponse.toolExecutionRequests)
                }
            } else {
                AiMessage.from(llmResponse.text ?: "")
            }
            messages.add(aiMessage)

            // 非流式模式下推送思考内容
            if (!config.streaming && !llmResponse.text.isNullOrEmpty()) {
                callback.onThinking(iterations, llmResponse.text)
            }

            // 如果没有工具调用，Agent 认为完成了
            if (!llmResponse.hasToolExecutionRequests()) {
                PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
                val taskElapsed = System.currentTimeMillis() - taskStart
                PerfTracker.taskEnd("COMPLETE", iterations, totalTokens, taskElapsed, toolStats)
                val reply = llmResponse.text ?: ClawApplication.instance.getString(R.string.agent_task_completed)
                val callTrace = CallTracer.finalizeTrace(runId, "COMPLETE", reply)
                callback.onComplete(iterations, reply, totalTokens, callTrace)
                return
            }

            // 执行工具调用
            for (toolRequest in llmResponse.toolExecutionRequests) {
                if (cancelled.get()) {
                    PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
                    val taskElapsed = System.currentTimeMillis() - taskStart
                    PerfTracker.taskEnd("CANCELLED", iterations, totalTokens, taskElapsed, toolStats)
                    val cancelMsg = ClawApplication.instance.getString(R.string.agent_task_cancel)
                    val callTrace = CallTracer.finalizeTrace(runId, "CANCELLED", cancelMsg)
                    callback.onComplete(iterations, cancelMsg, totalTokens, callTrace, "CANCELLED")
                    return
                }

                val toolName = toolRequest.name() ?: ""
                val displayName = ToolRegistry.getInstance().getDisplayName(toolName)
                val toolArgs = toolRequest.arguments() ?: "{}"
                callback.onToolCall(iterations, toolName, displayName, toolArgs)

                // 解析参数
                val mapType = object : TypeToken<Map<String, Any>>() {}.type
                var params: Map<String, Any>? = try {
                    GSON.fromJson(toolArgs, mapType)
                } catch (e: Exception) {
                    HashMap()
                }
                if (params == null) params = HashMap()

                // 工具执行 + 计时
                PerfTracker.toolCallStart(iterations, toolName, toolArgs)
                val toolStart = System.currentTimeMillis()
                val result = ToolRegistry.getInstance().executeTool(toolName, params)
                val toolElapsed = System.currentTimeMillis() - toolStart

                // 统一 data 到 String 的转换用于 PerfTracker 和 Trace
                val dataStr = if (result.isSuccess) {
                    result.data?.let { d -> if (d is String) d else GSON.toJson(d) } ?: ""
                } else {
                    result.error ?: ""
                }

                PerfTracker.toolCallEnd(iterations, toolName, toolElapsed, result.isSuccess, dataStr)

                // 累计工具统计
                toolStats.getOrPut(toolName) { LongArray(2) }.also {
                    it[0] += toolElapsed
                    it[1]++
                }

                callback.onToolResult(iterations, toolName, displayName, result)

                if (toolName == "game_super_billiards_master" && !result.isSuccess) {
                    XLog.w(TAG, "Critical game tool failed, stopping task as ERROR: ${result.error}")
                    PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
                    val taskElapsed = System.currentTimeMillis() - taskStart
                    val errorMsg = "game_super_billiards_master 执行失败: ${result.error ?: "Unknown error"}"
                    PerfTracker.taskEnd("ERROR", iterations, totalTokens, taskElapsed, toolStats)
                    val callTrace = CallTracer.finalizeTrace(runId, "ERROR", errorMsg)
                    callback.onComplete(iterations, errorMsg, totalTokens, callTrace, "ERROR")
                    return
                }

                // 检测到系统弹窗阻塞 → 截图通知用户并结束任务
                if (!result.isSuccess && result.error == GetScreenInfoTool.SYSTEM_DIALOG_BLOCKED) {
                    XLog.w(TAG, "System dialog blocked, notifying user and stopping task")
                    PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
                    val taskElapsed = System.currentTimeMillis() - taskStart
                    PerfTracker.taskEnd("DIALOG_BLOCKED", iterations, totalTokens, taskElapsed, toolStats)
                    val callTrace = CallTracer.finalizeTrace(runId, "DIALOG_BLOCKED", "System dialog blocked")
                    callback.onSystemDialogBlocked(iterations, totalTokens, callTrace)
                    return
                }

                // finish 工具 → 任务完成
                if (toolName == "finish" && result.isSuccess) {
                    PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
                    val taskElapsed = System.currentTimeMillis() - taskStart
                    PerfTracker.taskEnd("FINISH", iterations, totalTokens, taskElapsed, toolStats)
                    val finishData = result.data?.let { d ->
                        if (d is String) d else GSON.toJson(d)
                    } ?: ClawApplication.instance.getString(R.string.agent_task_completed)
                    val callTrace = CallTracer.finalizeTrace(runId, "FINISH", finishData)
                    callback.onComplete(iterations, finishData, totalTokens, callTrace)
                    return
                }

                // 记录指纹用于死循环检测
                if (toolName == "get_screen_info" && result.isSuccess && result.data != null) {
                    lastScreenHash = result.data.toString().hashCode()
                } else if (toolName.isNotEmpty() && toolName != "get_screen_info") {
                    loopHistory.addLast(RoundFingerprint(lastScreenHash, "$toolName:$toolArgs"))
                    if (loopHistory.size > LOOP_DETECT_WINDOW) {
                        loopHistory.removeFirst()
                    }
                }

                // 添加工具结果到消息（data 可能是结构化 Map，如果是则转为 JSON 字符串传给 LLM）
                var resultDataForLlm = if (result.isSuccess) {
                    result.data?.let { d -> if (d is String) d else GSON.toJson(d) } ?: ""
                } else {
                    result.error ?: "Unknown error"
                }

                if (toolName != "get_screen_info" && toolName != "finish") {
                    val pageState = result.currentPage ?: ClawAccessibilityService.getInstance()?.let {
                        try { ClawAppManager.getSnapshot(it) } catch (_: Exception) { null }
                    }
                    if (!pageState.isNullOrEmpty()) {
                        resultDataForLlm += "\n\n【当前页面状态】\n$pageState"
                        lastScreenHash = pageState.hashCode()
                    }
                }

                messages.add(ToolExecutionResultMessage.from(toolRequest, resultDataForLlm))
            }

            // 死循环检测
            if (isStuckInLoop(loopHistory)) {
                XLog.w(TAG, "Dead loop detected at iteration $iterations")
                messages.add(
                    UserMessage.from(
                        "[系统提示] 检测到你连续多轮执行了相同的操作且屏幕没有变化，你可能陷入了死循环。" +
                        "请尝试完全不同的方法：按 press_back 回退、滑动页面寻找目标、或重新打开 App。" +
                        "如果确实无法完成任务，请调用 finish 说明原因。"
                    )
                )
                loopHistory.clear()
            }

            PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
        }

        val taskElapsed = System.currentTimeMillis() - taskStart
        if (cancelled.get()) {
            PerfTracker.taskEnd("CANCELLED", iterations, totalTokens, taskElapsed, toolStats)
            val cancelMsg = ClawApplication.instance.getString(R.string.agent_task_cancel)
            val callTrace = CallTracer.finalizeTrace(runId, "CANCELLED", cancelMsg)
            callback.onComplete(iterations, cancelMsg, totalTokens, callTrace, "CANCELLED")
        } else {
            PerfTracker.taskEnd("MAX_ITER", iterations, totalTokens, taskElapsed, toolStats)
            val maxIterMsg = "已达最大迭代次数 $maxIterations"
            val callTrace = CallTracer.finalizeTrace(runId, "MAX_ITER", maxIterMsg)
            callback.onComplete(iterations, maxIterMsg, totalTokens, callTrace, "MAX_ITER")
        }
        } finally {
            // 防内存泄漏：如遇意外异常导致 finalizeTrace 未被调用，清空残留 buffer
            CallTracer.discardBuffer(runId)
            CallTracer.clear()
            currentRunId = null
        }
    }

    override fun cancel() {
        cancelled.set(true)
        executor?.shutdownNow()
        executor = Executors.newSingleThreadExecutor()
    }

    override fun shutdown() {
        cancel()
        executor?.shutdownNow()
    }

    override fun isRunning(): Boolean = running.get()
}
