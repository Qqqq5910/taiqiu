package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.utils.DouyinLinkResolver
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.XLog

/**
 * 抖音进入直播间工具。
 *
 * 优先通过深链（Scheme）直达，失败时回退到模拟搜索。
 *
 * 深链流程：
 *   1. 从输入文本中提取抖音 URL
 *   2. 解析 room_id（短链 302 / Web 页面 HTML）
 *   3. 通过 snssdk1128://live?room_id=xxx 秒级直达
 *
 * 搜索兜底流程（深链不可用或输入为纯关键词时）：
 *   1. 导航到首页
 *   2. 点击首页搜索入口
 *   3. 在搜索框输入关键词
 *   4. 点击搜索按钮
 *   5. 在结果中寻找直播间入口并点击
 */
class EnterLiveTool : BaseTool() {

    companion object {
        private const val TAG = "EnterLive"
        private const val WAIT_MS = 1500L
        private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"
        private const val DEEP_LINK_WAIT_MS = 3000L
    }

    override fun getName() = "dy_enter_live"
    override fun getDisplayName() = "抖音-进入直播"

    override fun getDescriptionEN() = "Enter a Douyin live room by deep link (preferred) or searching for a link/keyword."
    override fun getDescriptionCN() = "通过深链直达或搜索进入指定的抖音直播间。支持分享口令、短链、长链和关键词。"

    override fun getParameters() = listOf(
        ToolParameter("link", "string", "直播间分享链接、分享口令文本或搜索关键词", true)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val link = params["link"] as? String ?: return ToolResult.error("缺少搜索内容 link")

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "准备进入直播间: $link")

        // ── 深链直达（优先） ────────────────────────────────────────
        val extractedUrl = DouyinLinkResolver.extractUrl(link)
        if (extractedUrl != null) {
            val roomId = DouyinLinkResolver.resolveRoomId(link)
            if (roomId != null) {
                val scheme = "snssdk1128://live?room_id=$roomId"
                if (service.openUri(scheme, DOUYIN_PKG)) {
                    Thread.sleep(DEEP_LINK_WAIT_MS)
                    val page = DouyinPageDetector.detect(service)
                    if (page == "live_room" || page == "anchor_live_room") {
                        return ToolResult.success(mapOf(
                            "method" to "deep_link",
                            "room_id" to roomId,
                            "message" to "已通过深链直达直播间"
                        ))
                    }
                    return ToolResult.error("深链已唤起但未进入直播间（可能直播已结束），当前页面: $page")
                }
            }
            XLog.w(TAG, "深链解析失败（roomId=$roomId），回退到搜索模式")
        }

        // ── 搜索兜底（原有逻辑） ──────────────────────────────────

        // 1. 导航到首页
        Log.i(TAG, "[Step 1] 导航到首页")
        val navTool = NavigateToTool()
        navTool.execute(mapOf("target" to "feed"))
        Thread.sleep(WAIT_MS)

        // 2. 点击搜索入口
        Log.i(TAG, "[Step 2] 点击搜索入口")
        if (!clickSearchEntry(service, screenW, screenH)) {
            return ToolResult.error("未找到搜索入口")
        }
        Thread.sleep(1000)

        // 3. 输入链接
        Log.i(TAG, "[Step 3] 输入链接...")
        if (!inputQuery(service, link)) {
            return ToolResult.error("输入链接失败")
        }
        Thread.sleep(500)

        // 4. 点击搜索执行
        Log.i(TAG, "[Step 4] 点击搜索执行...")
        if (!clickDoSearch(service, screenW, screenH)) {
            return ToolResult.error("点击搜索按钮失败")
        }
        Thread.sleep(3000) // 等待搜索结果加载或直达直播间

        // 5. 检查是否已经直达直播间
        val pageAfterSearch = DouyinPageDetector.detect(service)
        if (pageAfterSearch == "live_room" || pageAfterSearch == "anchor_live_room") {
            return ToolResult.success("已成功进入直播间")
        }

        // 6. 如果没直达，寻找并点击进入直播间入口
        Log.i(TAG, "[Step 6] 寻找直播间入口...")
        if (clickJoinLiveEntry(service, screenW, screenH)) {
            Thread.sleep(2000)
            val finalPage = DouyinPageDetector.detect(service)
            if (finalPage == "live_room" || finalPage == "anchor_live_room") {
                return ToolResult.success("已成功进入直播间")
            }
        }

        return ToolResult.error("未能进入直播间，请确认链接有效性 (当前页面: $pageAfterSearch)")
    }

    private fun clickSearchEntry(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        // 优先通过 ID 查找
        val idNodes = service.findNodesById(DouyinResIds.SEARCH_ENTRY_ID)
        val entry = PageUtils.pickVisibleNode(idNodes, screenW, screenH)
        if (entry != null) {
            val b = Rect()
            entry.getBoundsInScreen(b)
            val ok = service.performTap(b.centerX(), b.centerY())
            ClawAccessibilityService.recycleNodes(idNodes)
            return ok
        }
        ClawAccessibilityService.recycleNodes(idNodes)

        // 兜底：文字点击
        val textNodes = service.findNodesByText("搜索")
        val textEntry = textNodes.find {
            val b = Rect(); it.getBoundsInScreen(b)
            b.top < screenH * 0.2 && b.left > screenW * 0.5
        }
        val res = if (textEntry != null) {
            val b = Rect()
            textEntry.getBoundsInScreen(b)
            service.performTap(b.centerX(), b.centerY())
        } else false
        ClawAccessibilityService.recycleNodes(textNodes)
        return res
    }

    private fun inputQuery(service: ClawAccessibilityService, query: String): Boolean {
        val nodes = service.findNodesById(DouyinResIds.SEARCH_INPUT_ID)
        val input = PageUtils.pickVisibleNode(nodes, service.getScreenWidth(), service.getScreenHeight())
        return if (input != null) {
            val res = service.setNodeText(input, query)
            ClawAccessibilityService.recycleNodes(nodes)
            res
        } else {
            ClawAccessibilityService.recycleNodes(nodes)
            false
        }
    }

    private fun clickDoSearch(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        val nodes = service.findNodesByText("搜索")
        val btn = nodes.find {
            val b = Rect(); it.getBoundsInScreen(b)
            b.top < screenH * 0.2 && b.left > screenW * 0.7
        }
        return if (btn != null) {
            val b = Rect()
            btn.getBoundsInScreen(b)
            val res = service.performTap(b.centerX(), b.centerY())
            ClawAccessibilityService.recycleNodes(nodes)
            res
        } else {
            ClawAccessibilityService.recycleNodes(nodes)
            service.sendKeyEvent(66) // ENTER
            true
        }
    }

    private fun clickJoinLiveEntry(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        // 策略1：寻找包含“进入直播间”文字的节点
        val joinNodes = service.findNodesByText("进入直播间")
        val joinBtn = PageUtils.pickVisibleNode(joinNodes, screenW, screenH)
        if (joinBtn != null) {
            val b = Rect()
            joinBtn.getBoundsInScreen(b)
            service.performTap(b.centerX(), b.centerY())
            ClawAccessibilityService.recycleNodes(joinNodes)
            return true
        }
        ClawAccessibilityService.recycleNodes(joinNodes)

        // 策略2：寻找包含“直播中”文字的节点（通常在头像或卡片上）
        val liveNodes = service.findNodesByText("直播中")
        val liveEntry = PageUtils.pickVisibleNode(liveNodes, screenW, screenH)
        if (liveEntry != null) {
            val b = Rect()
            liveEntry.getBoundsInScreen(b)
            service.performTap(b.centerX(), b.centerY())
            ClawAccessibilityService.recycleNodes(liveNodes)
            return true
        }
        ClawAccessibilityService.recycleNodes(liveNodes)

        // 策略3：寻找包含“点击进入”或“观看直播”的节点
        val otherKeywords = listOf("点击进入", "观看直播", "直播间")
        for (kw in otherKeywords) {
            val nodes = service.findNodesByText(kw)
            val entry = PageUtils.pickVisibleNode(nodes, screenW, screenH)
            if (entry != null) {
                val b = Rect()
                entry.getBoundsInScreen(b)
                service.performTap(b.centerX(), b.centerY())
                ClawAccessibilityService.recycleNodes(nodes)
                return true
            }
            ClawAccessibilityService.recycleNodes(nodes)
        }

        return false
    }
}
