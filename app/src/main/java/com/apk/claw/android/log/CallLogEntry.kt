package com.apk.claw.android.log

import com.google.gson.annotations.SerializedName

/**
 * Langfuse 批量上报事件模型。
 *
 * 批量格式：{"batch": [LangfuseEventEnvelope, ...]}
 * 上传到后台服务器，后台直接转发到 Langfuse ingestion API：
 *   POST https://{host}/api/public/ingestion
 *
 * type 取值：
 *   "trace-create"      — 任务开始时创建 Trace（对应一次完整任务执行）
 *   "trace-create"      — 任务结束时用相同 traceId 再次发送 trace-create 以 merge 更新（Langfuse 不支持 trace-update 类型）
 *   "span-create"       — 工具调用 / 子步骤（op=tool / op=sub）
 *   "generation-create" — LLM 调用（op=llm）
 */
data class LangfuseEventEnvelope(
    val id: String,        // event 唯一 ID（UUID，Langfuse 用于幂等去重）
    val timestamp: String, // ISO 8601 UTC，事件产生时刻
    val type: String,      // 见上方 type 取值
    val body: Any,         // 具体类型见下方各 Body 类
)

data class LangfuseBatch(
    val batch: List<LangfuseEventEnvelope>,
)

// ── Trace ─────────────────────────────────────────────────────────────────────

data class TraceBody(
    val id: String,
    val name: String?,
    val input: Any?,
    val output: Any?,
    val metadata: Map<String, Any?>?,
    @SerializedName("user_id")
    val user_id: String?,
    @SerializedName("session_id")
    val session_id: String?,
    val tags: List<String>?,
)

data class TraceUpdateBody(
    val id: String,
    val output: Any?,
    val metadata: Map<String, Any?>?,
    @SerializedName("user_id")
    val user_id: String? = null,
    @SerializedName("session_id")
    val session_id: String? = null,
    val tags: List<String>? = null,
)

// ── Span（工具调用 / 子步骤）─────────────────────────────────────────────────

data class SpanBody(
    val id: String,
    val traceId: String,
    val name: String,
    val startTime: String,    // ISO 8601 UTC
    val endTime: String,      // ISO 8601 UTC
    val input: Any?,
    val output: Any?,
    val level: String,        // "DEFAULT" | "WARNING" | "ERROR"
    val statusMessage: String?,
    val metadata: Map<String, Any?>?,
)

// ── Generation（LLM 调用）────────────────────────────────────────────────────

data class GenerationBody(
    val id: String,
    val traceId: String,
    val name: String,
    val model: String?,
    val startTime: String,    // ISO 8601 UTC
    val endTime: String,      // ISO 8601 UTC
    val input: Any?,          // 序列化后的 message 列表
    val output: Any?,
    val usage: LangfuseUsage?,
    val level: String,        // "DEFAULT" | "ERROR"
    val statusMessage: String?,
    val metadata: Map<String, Any?>?,
)

data class LangfuseUsage(
    val input: Int,
    val output: Int,
    val total: Int,
)
