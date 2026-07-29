package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

class NotifyPublishResultTool : BaseTool() {

    override fun getName() = "notify_publish_result"
    override fun getDisplayName() = "通知发布结果"

    override fun getDescriptionEN() = """
        Compatibility tool for publish result notifications.
        Do not use this for new flows. Use floating_overlay with action="show_panel", template="publish_task" instead.
        This tool does not display UI directly; it returns suggested next_params for the Agent.
    """.trimIndent()

    override fun getDescriptionCN() = """
        发布结果通知兼容工具。
        新流程请直接调用 floating_overlay(action="show_panel", template="publish_task") 展示发布结果卡片。
        本工具不直接展示 UI，只返回供 Agent 使用的 next_params。
    """.trimIndent()

    override fun getParameters() = listOf(
        ToolParameter("result", "string", "发布验证结果：success（成功）或 failure（失败）", true),
        ToolParameter("message", "string", "附加说明文字", false),
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val result = requireString(params, "result").lowercase().trim()
        val message = optionalString(params, "message", "")
        return when (result) {
            "success", "failure" -> ToolResult.success(
                mapOf(
                    "notified" to false,
                    "result" to result,
                    "message" to message,
                    "next_tool" to "floating_overlay",
                    "next_params" to nextParams(result, message),
                    "reason" to "旧 assistant overlay 通知链路已移除，请由 Agent 显式调用 floating_overlay(template=publish_task) 展示发布结果 UI。",
                ),
            )
            else -> ToolResult.error("未知的 result 值: \"$result\"，支持：success | failure")
        }
    }

    private fun nextParams(result: String, message: String): Map<String, Any> {
        val params = mutableMapOf<String, Any>(
            "action" to "show_panel",
            "template" to "publish_task",
            "stage" to if (result == "success") "publish_success" else "publish_failed",
        )
        if (message.isNotBlank()) {
            params["description"] = message
        }
        if (result == "success") {
            params["auto_dismiss_ms"] = 8000L
        }
        return params
    }
}
