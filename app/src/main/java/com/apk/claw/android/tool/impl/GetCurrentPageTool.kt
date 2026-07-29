package com.apk.claw.android.tool.impl

import com.apk.claw.android.core.ClawAppManager
import com.apk.claw.android.core.DefaultHandler
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 获取当前页面类型 + 屏幕内容摘要。
 *
 * 核心重构：支持多 App 插件。根据当前活跃 App 自动切换检测器和处理器。
 */
class GetCurrentPageTool : BaseTool() {

    override fun getName() = "get_current_page"
    override fun getDisplayName() = "获取当前页面"

    override fun getDescriptionEN() =
        "Detect the current app and page type, and return a summary of visible screen content. " +
        "No parameters required."

    override fun getDescriptionCN() =
        "检测当前活跃的 App 和页面类型，并返回屏幕可见内容摘要。无需任何参数。"

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val snapshotXml = ClawAppManager.getSnapshot(service)
        return ToolResult.success(snapshotXml)
    }
}
