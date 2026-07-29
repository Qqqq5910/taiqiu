package com.apk.claw.android.tool

class ToolResult private constructor(
    val isSuccess: Boolean,
    var data: Any?,
    val error: String?,
    var currentPage: String? = null,
    var timestamp: String? = null,
    /** base64 编码的图片内容（不含 data URI 前缀），非空时 DefaultAgentService 会额外注入 UserMessage(ImageContent) */
    val imageBase64: String? = null,
    /** 图片 MIME 类型，默认 image/jpeg */
    val imageMimeType: String = "image/jpeg",
) {
    companion object {
        @JvmStatic
        fun success(data: Any): ToolResult = ToolResult(true, data, null)

        @JvmStatic
        fun error(error: String): ToolResult = ToolResult(false, null, error)

        /** 成功结果 + 附带图片（LLM 可直接查看） */
        @JvmStatic
        fun successWithImage(
            data: Any,
            imageBase64: String,
            mimeType: String = "image/jpeg",
        ): ToolResult = ToolResult(
            isSuccess   = true,
            data        = data,
            error       = null,
            imageBase64 = imageBase64,
            imageMimeType = mimeType,
        )
    }

    fun appendPageInfo(pageInfo: String): ToolResult {
        this.currentPage = pageInfo
        return this
    }

    /**
     * 将当前页面语义快照合并进 [data] 的 "page_state" key。
     *
     * 合并规则：
     *   data is Map  → 直接插入 "page_state"
     *   data is String → 转换为 {"result": "...", "page_state": {...}}
     *   data is null  → 设为 {"page_state": {...}}
     *   其他类型      → 转换为 {"result": data, "page_state": {...}}
     */
    fun appendPageState(pageState: Map<String, Any?>): ToolResult {
        data = when (val d = data) {
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                (d as Map<String, Any?>).toMutableMap().also { it["page_state"] = pageState }
            }
            is String -> mapOf("result" to d, "page_state" to pageState)
            null      -> mapOf("page_state" to pageState)
            else      -> mapOf("result" to d,  "page_state" to pageState)
        }
        return this
    }

    /**
     * 将当前页面语义快照（XML 字符串）直接拼入 data。
     *
     * 当 data 为 null 或 String 时，直接将 data 设为 XML 字符串，
     * DefaultAgentService 会原样传给 LLM（无 GSON 二次转义）。
     * 当 data 为 Map 时，将 XML 作为 "page_state" 字段插入 Map，
     * 整体仍由 GSON 序列化（page_state 值为 XML 字符串）。
     */
    fun appendPageState(pageStateXml: String): ToolResult {
        data = when (val d = data) {
            null      -> pageStateXml
            is String -> "$d\n$pageStateXml"
            is Map<*, *> -> {
                @Suppress("UNCHECKED_CAST")
                (d as Map<String, Any?>).toMutableMap().also { it["page_state"] = pageStateXml }
            }
            else -> "$d\n$pageStateXml"
        }
        return this
    }

    fun appendTimestamp(ts: String): ToolResult {
        this.timestamp = ts
        return this
    }

    override fun toString(): String = if (isSuccess) {
        "ToolResult{success=true, data='$data', page='$currentPage', time='$timestamp'}"
    } else {
        "ToolResult{success=false, error='$error', page='$currentPage', time='$timestamp'}"
    }
}
