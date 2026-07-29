package com.apk.claw.android.log

import android.util.Log
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.agent.llm.LlmResponse
import com.apk.claw.android.tool.ToolResult
import com.google.gson.Gson
import dev.langchain4j.data.message.AiMessage
import dev.langchain4j.data.message.ChatMessage
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.ToolExecutionResultMessage
import dev.langchain4j.data.message.UserMessage
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * 函数调用追踪器，产生 Langfuse 批量事件。
 *
 * 使用方式：
 *   1. 任务开始：CallTracer.bind(CallContext(...))    — 自动 emit trace-create
 *   2. 工具层：  CallTracer.recordTool(...)           — emit span-create
 *   3. LLM 层：  CallTracer.trackLlm { ... }         — emit generation-create
 *   4. 子步骤：  CallTracer.recordSub(...)            — emit span-create
 *   5. 任务结束：CallTracer.finalizeTrace(...)         — emit trace-create(update)，保存 batch JSON，返回全量事件
 *
 * 本地文件保存路径：
 *   /sdcard/Android/data/{pkg}/files/call_logs/{yyyyMMdd_HHmmss}_{runId8}.json
 * 文件内容为 Langfuse batch 格式：{"batch": [...events]}，可直接 POST 到 Langfuse ingestion API。
 */
object CallTracer {

    private const val TAG = "CallTracer"
    private val GSON = Gson()
    private val SDF_FILE = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
    private val SDF_ISO = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    // ThreadLocal：绑定当前任务上下文（供 recordTool / trackLlm 自动读取）
    private val contextHolder = ThreadLocal<CallContext?>()

    // 内存缓冲区：run_id → 已产生的 Langfuse 事件列表
    private val taskBuffers = HashMap<String, MutableList<LangfuseEventEnvelope>>()

    // 文件名缓存：run_id → filename（同一任务写同一文件）
    private val runFileNames = HashMap<String, String>()

    // ── 时间工具 ──────────────────────────────────────────────────────────────

    private fun nowIso(): String = synchronized(SDF_ISO) { SDF_ISO.format(Date()) }

    private fun msToIso(ms: Long): String = synchronized(SDF_ISO) { SDF_ISO.format(Date(ms)) }

    private fun newId(): String = UUID.randomUUID().toString()

    // ── Context 管理 ──────────────────────────────────────────────────────────

    /**
     * 绑定任务上下文，同时 emit trace-create 事件。
     * 在 DefaultAgentService.runAgentLoop 开头调用。
     */
    fun bind(ctx: CallContext) {
        contextHolder.set(ctx)
        val event = LangfuseEventEnvelope(
            id        = newId(),
            timestamp = nowIso(),
            type      = "trace-create",
            body      = TraceBody(
                id        = ctx.runId,
                name      = ctx.userQuery.take(200),
                input     = mapOf("query" to ctx.userQuery),
                output    = null,
                metadata  = buildMap {
                    put("channel", ctx.channel)
                    put("device", "${ctx.deviceBrand} ${ctx.deviceModel}")
                    put("appVersion", ctx.appVersion)
                    if (ctx.a2aId.isNotEmpty())    put("MQTT_USERNAME", ctx.a2aId)
                    if (ctx.sessionId.isNotEmpty()) put("sessionId", ctx.sessionId)
                    if (ctx.planId.isNotEmpty())    put("planId", ctx.planId)
                },
                user_id    = if (ctx.a2aId.isNotEmpty()) ctx.a2aId else ctx.feishuUserId.takeIf { it.isNotEmpty() },
                session_id = ctx.sessionId.takeIf { it.isNotEmpty() },
                tags      = null,
            )
        )
        addToBuffer(ctx.runId, event)
        Log.d(TAG, "Trace started: runId=${ctx.runId.take(8)} query=${ctx.userQuery.take(80)}")
    }

    /**
     * 清除 ThreadLocal 绑定。在 runAgentLoop 的 finally 块调用。
     */
    fun clear() {
        contextHolder.remove()
    }

    /**
     * 丢弃指定 runId 的缓冲区（用于 finally 块防内存泄漏）。
     * 若 finalizeTrace 已正常调用，缓冲区已清空，此方法为空操作。
     */
    fun discardBuffer(runId: String) {
        synchronized(taskBuffers) {
            taskBuffers.remove(runId)
        }
    }

    // ── 工具层 ────────────────────────────────────────────────────────────────

    fun recordTool(
        name:    String,
        params:  Map<String, Any?>,
        startMs: Long,
        result:  ToolResult,
    ) {
        val ctx = contextHolder.get() ?: return
        val event = LangfuseEventEnvelope(
            id        = newId(),
            timestamp = nowIso(),
            type      = "span-create",
            body      = SpanBody(
                id            = newId(),
                traceId       = ctx.runId,
                name          = name,
                startTime     = msToIso(startMs),
                endTime       = msToIso(System.currentTimeMillis()),
                input         = params,
                output        = if (result.isSuccess) result.data else null,
                level         = if (result.isSuccess) "DEFAULT" else "ERROR",
                statusMessage = result.error,
                metadata      = buildMap {
                    result.currentPage?.let { put("currentPage", it) }
                    if (result.imageBase64 != null) put("hasImage", true)
                }.ifEmpty { null },
            )
        )
        addToBuffer(ctx.runId, event)
    }

    // ── LLM 层 ────────────────────────────────────────────────────────────────

    fun trackLlm(
        model:         String,
        hasImageInput: Boolean,
        messages:      List<ChatMessage>,
        iteration:     Int,
        block:         () -> LlmResponse,
    ): LlmResponse {
        val ctx = contextHolder.get() ?: return block()
        val start        = System.currentTimeMillis()
        val generationId = newId()
        return try {
            val response  = block()
            val toolCalls = response.toolExecutionRequests.map { req ->
                mapOf("name" to (req.name() ?: ""), "args" to (req.arguments() ?: "").take(2000))
            }
            val event = LangfuseEventEnvelope(
                id        = newId(),
                timestamp = nowIso(),
                type      = "generation-create",
                body      = GenerationBody(
                    id            = generationId,
                    traceId       = ctx.runId,
                    name          = "llm.chat",
                    model         = model,
                    startTime     = msToIso(start),
                    endTime       = msToIso(System.currentTimeMillis()),
                    input         = serializeMessages(messages),
                    output        = mapOf(
                        "text"       to (response.text ?: "").take(5000),
                        "tool_calls" to toolCalls,
                    ),
                    usage         = response.tokenUsage?.let {
                        LangfuseUsage(
                            input  = it.inputTokenCount()  ?: 0,
                            output = it.outputTokenCount() ?: 0,
                            total  = it.totalTokenCount()  ?: 0,
                        )
                    },
                    level         = "DEFAULT",
                    statusMessage = null,
                    metadata      = mapOf(
                        "iteration"     to iteration,
                        "hasImageInput" to hasImageInput,
                        "messageCount"  to messages.size,
                    ),
                )
            )
            addToBuffer(ctx.runId, event)
            response
        } catch (e: Exception) {
            val event = LangfuseEventEnvelope(
                id        = newId(),
                timestamp = nowIso(),
                type      = "generation-create",
                body      = GenerationBody(
                    id            = generationId,
                    traceId       = ctx.runId,
                    name          = "llm.chat",
                    model         = model,
                    startTime     = msToIso(start),
                    endTime       = msToIso(System.currentTimeMillis()),
                    input         = serializeMessages(messages),
                    output        = null,
                    usage         = null,
                    level         = "ERROR",
                    statusMessage = e.toString(),
                    metadata      = mapOf(
                        "iteration"     to iteration,
                        "hasImageInput" to hasImageInput,
                    ),
                )
            )
            addToBuffer(ctx.runId, event)
            throw e
        }
    }

    // ── 子步骤层 ──────────────────────────────────────────────────────────────

    fun recordSub(
        name:    String,
        startMs: Long,
        extra:   Map<String, Any?> = emptyMap(),
    ) {
        val ctx = contextHolder.get() ?: return
        val event = LangfuseEventEnvelope(
            id        = newId(),
            timestamp = nowIso(),
            type      = "span-create",
            body      = SpanBody(
                id            = newId(),
                traceId       = ctx.runId,
                name          = name,
                startTime     = msToIso(startMs),
                endTime       = msToIso(System.currentTimeMillis()),
                input         = null,
                output        = null,
                level         = "DEFAULT",
                statusMessage = null,
                metadata      = extra.ifEmpty { null },
            )
        )
        addToBuffer(ctx.runId, event)
    }

    // ── 任务结束 ──────────────────────────────────────────────────────────────

    /**
     * 添加 trace-update 事件，保存 batch JSON 文件，返回全量事件列表并清空缓冲区。
     *
     * @param internalStatus "COMPLETE" | "FINISH" | "CANCELLED" | "MAX_ITER" | "ERROR" | "DIALOG_BLOCKED"
     * @param output 最终输出内容（成功时为回答文本，失败时为错误描述）
     */
    fun finalizeTrace(
        runId:          String,
        internalStatus: String,
        output:         Any?,
    ): List<LangfuseEventEnvelope> {
        val ctx = contextHolder.get()
        val (traceOutput, tags) = when (internalStatus) {
            "COMPLETE", "FINISH" ->
                output to listOf("status:success")
            "MAX_ITER" ->
                mapOf("error" to "Reached maximum iterations", "detail" to output) to
                    listOf("status:error", "reason:max_iter")
            "CANCELLED" ->
                mapOf("error" to "Task cancelled", "detail" to output) to
                    listOf("status:cancelled")
            "DIALOG_BLOCKED" ->
                mapOf("error" to "System dialog blocked execution") to
                    listOf("status:error", "reason:dialog_blocked")
            else -> // "ERROR" and anything unexpected
                mapOf("error" to output) to listOf("status:error")
        }

        val statusMessage = when (internalStatus) {
            "MAX_ITER"       -> "Reached maximum iterations"
            "CANCELLED"      -> "Task cancelled"
            "DIALOG_BLOCKED" -> "System dialog blocked"
            "ERROR"          -> output?.toString()
            else             -> null
        }

        val updateEvent = LangfuseEventEnvelope(
            id        = newId(),
            timestamp = nowIso(),
            type      = "trace-create",
            body      = TraceUpdateBody(
                id        = runId,
                output    = traceOutput,
                metadata  = buildMap {
                    put("finalStatus", internalStatus)
                    statusMessage?.let { put("statusMessage", it) }
                },
                user_id    = ctx?.let { if (it.a2aId.isNotEmpty()) it.a2aId else it.feishuUserId.takeIf { it.isNotEmpty() } },
                session_id = ctx?.sessionId?.takeIf { it.isNotEmpty() },
                tags      = tags,
            )
        )

        val events = synchronized(taskBuffers) {
            val buf = taskBuffers.getOrPut(runId) { mutableListOf() }
            buf.add(updateEvent)
            taskBuffers.remove(runId) ?: emptyList()
        }

        saveBatchToFile(runId, events)
        return events
    }

    // ── 内部工具 ──────────────────────────────────────────────────────────────

    private fun addToBuffer(runId: String, event: LangfuseEventEnvelope) {
        synchronized(taskBuffers) {
            taskBuffers.getOrPut(runId) { mutableListOf() }.add(event)
        }
    }

    private fun saveBatchToFile(runId: String, events: List<LangfuseEventEnvelope>) {
        try {
            // 使用 Internal Storage（getFilesDir），adb run-as 可访问，避免 Android 11+ scoped storage 限制
            val dir = File(ClawApplication.instance.filesDir, "call_logs")
            dir.mkdirs()
            val filename = runFileNames.getOrPut(runId) {
                "${SDF_FILE.format(Date())}_${runId.take(8)}.json"
            }
            FileWriter(File(dir, filename)).use { w ->
                w.write(GSON.toJson(LangfuseBatch(events)))
            }
            Log.d(TAG, "Batch saved: $filename (${events.size} events)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save batch: ${e.message}")
        }
    }

    /**
     * 将 LangChain4j ChatMessage 列表序列化为可读 JSON，内容适当截断避免超大 payload。
     */
    private fun serializeMessages(messages: List<ChatMessage>): List<Map<String, Any?>> {
        return messages.map { msg ->
            when (msg) {
                is SystemMessage ->
                    mapOf("role" to "system", "content" to msg.text().take(10000))
                is UserMessage ->
                    if (msg.hasSingleText())
                        mapOf("role" to "user", "content" to msg.singleText().take(5000))
                    else
                        mapOf("role" to "user", "content" to "[multimodal: ${msg.contents().size} parts]")
                is AiMessage -> buildMap {
                    put("role", "assistant")
                    put("content", (msg.text() ?: "").take(5000))
                    if (msg.hasToolExecutionRequests()) {
                        put("tool_calls", msg.toolExecutionRequests().map {
                            mapOf("name" to it.name(), "args" to (it.arguments() ?: "").take(2000))
                        })
                    }
                }
                is ToolExecutionResultMessage ->
                    mapOf("role" to "tool", "name" to msg.toolName(), "content" to msg.text().take(5000))
                else ->
                    mapOf("role" to "unknown", "content" to msg.toString().take(1000))
            }
        }
    }
}
