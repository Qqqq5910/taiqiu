package com.apk.claw.android

import com.apk.claw.android.agent.AgentCallback
import com.apk.claw.android.agent.AgentConfig
import com.apk.claw.android.agent.AgentService
import com.apk.claw.android.agent.AgentServiceFactory
import com.apk.claw.android.assistant.sync.AssistantExecutionEvent
import com.apk.claw.android.channel.Channel
import com.apk.claw.android.log.LangfuseEventEnvelope
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.XLog

/**
 * 任务编排器，负责 Agent 生命周期管理、任务锁、任务执行与回调处理。
 *
 * @param agentConfigProvider 延迟获取最新 AgentConfig 的回调
 * @param onTaskFinished 每次任务结束（成功/失败/取消）后的通知，用于刷新用户信息等
 */
class TaskOrchestrator(
    private val agentConfigProvider: () -> AgentConfig,
    private val onTaskFinished: () -> Unit
) {

    companion object {
        private const val TAG = "TaskOrchestrator"

        /**
         * 全局取消回调，由 MqttChannelHandler 收到 tasks/cancel 时调用。
         * 在 AppViewModel 构建 TaskOrchestrator 后注册。
         */
        @Volatile
        var cancelCallback: ((String?) -> Unit)? = null
    }

    private lateinit var agentService: AgentService

    internal var executionEventSink: (AssistantExecutionEvent) -> Unit = {}

    private val taskLock = Any()
    @Volatile
    var inProgressTaskMessageId: String = ""
        private set
    @Volatile
    var inProgressTaskChannel: Channel? = null
        private set

    // ==================== Agent 生命周期 ====================

    fun initAgent() {
        agentService = AgentServiceFactory.create()
        try {
            agentService.initialize(agentConfigProvider())
        } catch (e: Exception) {
            XLog.e(TAG, "Failed to initialize AgentService", e)
        }
    }

    fun updateAgentConfig(): Boolean {
        if (isTaskRunning()) {
            XLog.w(TAG, "Skip updating agent config because task is running: taskId=$inProgressTaskMessageId")
            return false
        }
        return try {
            val config = agentConfigProvider()
            if (::agentService.isInitialized) {
                agentService.updateConfig(config)
                true
            } else {
                XLog.w(TAG, "AgentService not initialized, initializing with new config")
                agentService = AgentServiceFactory.create()
                agentService.initialize(config)
                true
            }
        } catch (e: Exception) {
            XLog.e(TAG, "Failed to update agent config", e)
            false
        }
    }

    // ==================== 任务锁 ====================

    /**
     * 原子地尝试获取任务锁。如果当前无任务在执行，则标记为占用并返回 true；否则返回 false。
     */
    fun tryAcquireTask(messageId: String, channel: Channel): Boolean {
        synchronized(taskLock) {
            if (inProgressTaskMessageId.isNotEmpty()) return false
            inProgressTaskMessageId = messageId
            inProgressTaskChannel = channel
            return true
        }
    }

    /**
     * 释放任务锁，返回释放前的 (channel, messageId) 供调用方使用。
     */
    private fun releaseTask(): Pair<Channel?, String> {
        synchronized(taskLock) {
            val ch = inProgressTaskChannel
            val id = inProgressTaskMessageId
            inProgressTaskMessageId = ""
            inProgressTaskChannel = null
            return ch to id
        }
    }

    fun isTaskRunning(): Boolean {
        synchronized(taskLock) {
            return inProgressTaskMessageId.isNotEmpty()
        }
    }

    // ==================== 任务执行 ====================

    /**
     * 发送取消信号给正在运行的 Agent。
     *
     * 不立即释放任务锁也不发送消息——Agent 循环检测到 cancelled 标志后会自然退出，
     * 最终由 callback.onComplete 释放任务锁并将 callTrace 同步。
     */
    fun cancelCurrentTask() {
        if (!isTaskRunning()) return
        if (::agentService.isInitialized) {
            agentService.cancel()
        }
    }

    fun submitTask(
        channel:       Channel,
        task:          String,
        messageID:     String,
        extraMetadata: Map<String, String> = emptyMap(),
    ): Boolean {
        if (!tryAcquireTask(messageID, channel)) return false
        startNewTask(channel, task, messageID, extraMetadata)
        return true
    }

    fun startNewTask(
        channel:       Channel,
        task:          String,
        messageID:     String,
        extraMetadata: Map<String, String> = emptyMap(),
    ) {
        if (!::agentService.isInitialized) {
            XLog.e(TAG, "AgentService not initialized, attempting to initialize")
            try {
                agentService = AgentServiceFactory.create()
                agentService.initialize(agentConfigProvider())
            } catch (e: Exception) {
                XLog.e(TAG, "Failed to initialize AgentService", e)
                releaseTask()
                executionEventSink(
                    AssistantExecutionEvent.TaskStartRejected(
                        taskId = messageID,
                        reason = ClawApplication.instance.getString(R.string.channel_msg_service_not_ready),
                    ),
                )
                return
            }
        }

        val taskMetadata = mapOf(
            "feishu_user_id" to messageID,
            "channel"        to channel.name,
        ) + extraMetadata
        agentService.executeTask(task, taskMetadata, object : AgentCallback {
            override fun onLoopStart(round: Int) {
                executionEventSink(AssistantExecutionEvent.TaskLoopUpdated(taskId = messageID, round = round))
                if (round == 1) {
                    executionEventSink(AssistantExecutionEvent.TaskStarted(taskId = messageID))
                }
            }

            override fun onThinking(round: Int, thought: String) {
                if (thought.isNotEmpty()) {
                    executionEventSink(AssistantExecutionEvent.TaskThinking(taskId = messageID, text = thought))
                }
            }

            override fun onToolCall(round: Int, toolId: String, toolName: String, parameters: String) {
            }

            override fun onToolResult(round: Int, toolId: String, toolName: String, result: ToolResult) {
                val app = ClawApplication.instance
                val status = if (result.isSuccess) app.getString(R.string.channel_msg_tool_success) else app.getString(R.string.channel_msg_tool_failure)

                executionEventSink(
                    AssistantExecutionEvent.TaskToolFinished(
                        taskId = messageID,
                        toolName = toolName,
                        success = result.isSuccess,
                        message = if (toolId == "finish") {
                            val dataRaw = if (result.isSuccess) result.data else result.error
                            when (dataRaw) {
                                is String -> dataRaw
                                null -> ""
                                else -> com.apk.claw.android.tool.BaseTool.GSON.toJson(dataRaw)
                            }.let { if (it.length > 1500) it.substring(0, 1500) + "...(truncated)" else it }
                        } else {
                            app.getString(R.string.channel_msg_tool_execution, toolName, status)
                        },
                    ),
                )

                val dataRaw = if (result.isSuccess) result.data else result.error
                var dataStr = when (dataRaw) {
                    is String -> dataRaw
                    null -> ""
                    else -> com.apk.claw.android.tool.BaseTool.GSON.toJson(dataRaw)
                }

                if (dataStr.length > 1500) {
                    dataStr = dataStr.substring(0, 1500) + "...(truncated)"
                }
                XLog.e(TAG, "onToolResult: $toolName, $status $dataStr")
            }

            override fun onComplete(round: Int, finalAnswer: String, totalTokens: Int, callTrace: List<LangfuseEventEnvelope>, status: String) {

                val (_, id) = releaseTask()
                val finishedTaskId = id.ifEmpty { messageID }

                val finishedEvent = when (status.uppercase()) {
                    "CANCELLED" -> AssistantExecutionEvent.TaskCancelled(
                        taskId = finishedTaskId,
                        finalReply = finalAnswer,
                        callTrace = callTrace,
                        totalTokens = totalTokens,
                    )
                    else -> AssistantExecutionEvent.TaskCompleted(
                        taskId = finishedTaskId,
                        finalReply = finalAnswer,
                        status = status,
                        callTrace = callTrace,
                        totalTokens = totalTokens,
                    )
                }
                executionEventSink(finishedEvent)

                onTaskFinished()
            }

            override fun onError(round: Int, error: Exception, totalTokens: Int, callTrace: List<LangfuseEventEnvelope>) {
                XLog.e(TAG, "onError: ${error.message}, totalTokens=$totalTokens", error)
                val (_, id) = releaseTask()
                val errorMsg = error.message ?: "Unknown error"
                executionEventSink(
                    AssistantExecutionEvent.TaskFailed(
                        taskId = id.ifEmpty { messageID },
                        error = errorMsg,
                        callTrace = callTrace,
                        totalTokens = totalTokens,
                    ),
                )
                onTaskFinished()
            }

            override fun onSystemDialogBlocked(round: Int, totalTokens: Int, callTrace: List<LangfuseEventEnvelope>) {
                XLog.w(TAG, "onSystemDialogBlocked: round=$round, totalTokens=$totalTokens")
                val (_, id) = releaseTask()
                val taskId = id.ifEmpty { messageID }
                executionEventSink(
                    AssistantExecutionEvent.TaskFailed(
                        taskId = taskId,
                        error = ClawApplication.instance.getString(R.string.channel_msg_system_dialog_blocked),
                        callTrace = callTrace,
                        totalTokens = totalTokens,
                    ),
                )

                try {
                    val svc = ClawAccessibilityService.getInstance()
                    val bitmap = svc?.takeScreenshot(5000)
                    if (bitmap != null) {
                        val stream = java.io.ByteArrayOutputStream()
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 80, stream)
                        bitmap.recycle()
                        executionEventSink(
                            AssistantExecutionEvent.TaskImageReady(
                                taskId = taskId,
                                imageBytes = stream.toByteArray(),
                            ),
                        )
                    }
                } catch (e: Exception) {
                    XLog.e(TAG, "Failed to send screenshot for system dialog", e)
                }
                onTaskFinished()
            }
        })
    }
}
