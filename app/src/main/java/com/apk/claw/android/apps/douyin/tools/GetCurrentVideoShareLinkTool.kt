package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.UiWaitUtils
import com.apk.claw.android.utils.XLog

/**
 * 获取自己当前正在播放的作品分享链接。
 *
 * 前置条件：调用前必须确保当前页面已经停留在自己作品的播放页。
 *
 * 流程：
 * 1. 等待并点击「更多」
 * 2. 等待并点击「分享链接」
 * 3. 切回 SwarmClaw 读取剪贴板
 * 4. 返回抖音并返回分享链接
 */
class GetCurrentVideoShareLinkTool : BaseTool() {

    companion object {
        private const val TAG = "GetCurrentVideoShareLink"
        private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"
        private const val SWARMCLAW_PKG = "com.apk.claw.android"
        private val URL_PATTERN = Regex("https://v\\.douyin\\.com/[a-zA-Z0-9_\\-]+")
    }

    override fun getName() = "dy_get_current_video_share_link"
    override fun getDisplayName() = "获取自己当前播放的作品分享链接"
    override fun getDescriptionEN() = "Get the share link of the currently playing own Douyin video. Precondition: the current page must be the playback page of your own video."
    override fun getDescriptionCN() = "获取自己当前正在播放的作品分享链接。前置条件：当前页面必须已经停留在自己作品的播放页。"
    override fun getParameters() = emptyList<ToolParameter>()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val moreNode = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "更多，按钮") {
            service.findNodesByContentDescription("更多，按钮", MatchMode.EXACT)
        } ?: return ToolResult.error("未找到 content-desc='更多，按钮' 节点，请确认当前是否在自己作品的播放页")
        try {
            val clicked = service.clickNode(moreNode)
            if (!clicked) {
                return ToolResult.error("点击 content-desc='更多，按钮' 失败")
            }
            UiWaitUtils.humanSleep(1.5, 0.3)
        } finally {
            moreNode.recycle()
        }

        var shareLinkNode = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 3000L, desc = "分享链接") {
            service.findNodesByText("分享链接", MatchMode.EXACT)
        }
        if (shareLinkNode == null) {
            val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
            val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
            val startX = (screenW * 0.75).toInt()
            val endX = (screenW * 0.45).toInt()
            val y = (screenH * 0.89).toInt()
            service.performSwipe(startX, y, endX, y, 500)
            UiWaitUtils.humanSleep(0.8, 0.2)
            shareLinkNode = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 3000L, desc = "分享链接-左滑后重试") {
                service.findNodesByText("分享链接", MatchMode.EXACT)
            }
        }
        shareLinkNode ?: return ToolResult.error("未找到 '分享链接' 节点")
        try {
            service.clickNode(shareLinkNode)
        } finally {
            shareLinkNode.recycle()
        }
        UiWaitUtils.humanSleep(1.5, 0.3)

        val shareRestricted = UiWaitUtils.waitForNode(timeoutMs = 2000L, desc = "视频限制分享弹窗") {
            service.findNodesByText("该视频已被限制分享", MatchMode.CONTAINS)
        }
        if (shareRestricted) {
            XLog.w(TAG, "[Step 2] 检测到视频限制分享弹窗: 该视频已被限制分享")
            return ToolResult.error("获取作品分享链接失败：该视频已被限制分享。这是抖音平台限制，不是临时异常；请不要重试该工具，也不要再次尝试获取此视频分享链接。")
        }

        // 打开 app 到前台，进程有焦点后可读剪贴板
        service.openApp(SWARMCLAW_PKG)
        UiWaitUtils.humanSleep(2.5, 0.2)

        val rawText = service.getClipboardText()

        service.openApp(DOUYIN_PKG)

        if (rawText.isNullOrBlank()) {
            return ToolResult.error("剪贴板为空，读取作品分享链接失败")
        }

        val link = URL_PATTERN.find(rawText)?.value ?: rawText

        service.pressBack()
        UiWaitUtils.humanSleep(0.7, 0.2)

        return ToolResult.success(mapOf(
            "share_link" to link,
            "raw_clipboard" to rawText,
            "message" to "成功获取当前作品分享链接"
        ))
    }
}
