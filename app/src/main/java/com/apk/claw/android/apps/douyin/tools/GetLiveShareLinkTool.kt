package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import com.apk.claw.android.apps.douyin.popupBlockedError
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.XLog

class GetLiveShareLinkTool : BaseTool() {

    companion object {
        private const val TAG = "GetLiveShareLink"
        private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"
        private const val SWARMCLAW_PKG = "com.apk.claw.android"
        private val URL_PATTERN = Regex("https://v\\.douyin\\.com/[a-zA-Z0-9_\\-]+")
    }

    override fun getName() = "dy_get_live_share_link"
    override fun getDisplayName() = "抖音-获取直播分享链接"
    override fun getDescriptionEN() = "Get the share link of the current live room (for anchors)."
    override fun getDescriptionCN() = "获取当前直播间的分享链接（适用于主播端）。"
    override fun getParameters() = emptyList<ToolParameter>()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        // 0. 确保在主播直播间，如果不在则尝试返回（最多5次）
        var foundAnchorRoom = false
        for (i in 1..3) {
            val currentPage = com.apk.claw.android.apps.douyin.DouyinPageDetector.detect(service)
            if (currentPage == "anchor_live_room") {
                foundAnchorRoom = true
                break
            }
            XLog.w(TAG, "不在主播直播间，尝试返回...")
            service.pressBack()
            Thread.sleep(3000)
        }

        if (!foundAnchorRoom) {
            return popupBlockedError("当前不在主播直播间页面。请确认是否已开启直播；如果页面被弹窗遮挡，请按提示处理")
        }

        // 1. 点击"更多"
        if (!clickByText(service, "更多", screenW, screenH))
            return popupBlockedError("未找到 '更多' 按钮，请确认是否在主播直播间")
        Thread.sleep(1500)

        // 2. 点击"分享"
        if (!clickByText(service, "分享", screenW, screenH))
            return popupBlockedError("未找到 '分享' 按钮")
        Thread.sleep(1500)

        // 3. 点击"复制链接"
        if (!clickByText(service, "复制链接", screenW, screenH) &&
            !clickByText(service, "复制", screenW, screenH))
            return popupBlockedError("未找到 '复制链接' 按钮。可能分享面板未打开、分享入口样式变化，或页面被弹窗遮挡")
        Thread.sleep(500)

        // 4. 打开 SwarmClaw 到前台，进程有焦点后可读剪贴板
        service.openApp(SWARMCLAW_PKG)
        Thread.sleep(2500)

        val rawText = service.getClipboardText()

        // 5. 返回抖音
        service.openApp(DOUYIN_PKG)

        if (rawText.isNullOrBlank())
            return popupBlockedError("剪贴板为空，读取失败。可能复制链接未成功，或分享/复制流程被弹窗打断；请回到直播间确认弹窗已关闭")

        val link = URL_PATTERN.find(rawText)?.value ?: rawText

        return ToolResult.success(mapOf("share_link" to link, "message" to "成功获取直播间分享链接"))
    }

    private fun clickByText(service: ClawAccessibilityService, text: String, screenW: Int, screenH: Int): Boolean {
        val nodes = service.findNodesByText(text)
        return try {
            val node = nodes.find { it.text?.toString() == text || it.contentDescription?.toString() == text }
                ?: PageUtils.pickVisibleNode(nodes, screenW, screenH)
            if (node != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                service.performTap(b.centerX(), b.centerY())
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }
}
