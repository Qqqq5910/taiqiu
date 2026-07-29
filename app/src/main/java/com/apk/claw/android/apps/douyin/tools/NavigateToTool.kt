package com.apk.claw.android.apps.douyin.tools

import android.util.Log
import com.apk.claw.android.apps.douyin.utils.DouyinPopupHandler
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.ClawAppManager
import com.apk.claw.android.core.UniversalPageHandler
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
/**
 * 抖音页面导航工具。
 *
 * 通过 target 参数指定目标页面：
 *   推荐（默认）：全屏视频推荐流，含完整的滑动流检测与卡片模式修复逻辑
 *   朋友 / 消息 / 我 / 直播：点击底部对应 Tab 导航
 */
class NavigateToTool : BaseTool() {

    companion object {
        private const val TAG = "NavigateTo"
        private val DOUYIN_PACKAGES = setOf(
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite"
        )
        private const val DOUYIN_PKG      = "com.ss.android.ugc.aweme"
        private const val MAX_BACK_PRESSES = 20
        private const val WAIT_MS          = 500L

        /** 支持的导航目标（英文 key → 底部 Tab 文字）*/
        val TARGET_MAP = mapOf(
            "feed"        to "首页",   // 推荐流（首页Tab）
            "friends"     to "朋友",
            "messages"    to "消息",
            "my_profile"  to "我",
            "live"        to "直播"    // 直播流（直播Tab）
        )
    }

    override fun getName()        = "dy_navigate_to"
    override fun getDisplayName() = "抖音-页面导航"

    override fun getDescriptionEN() =
        "Navigate to a specific Douyin core page. " +
        "Supported targets: feed (recommendation flow), friends, messages, my_profile, live (live stream feed)."

    override fun getDescriptionCN() =
        "在抖音核心大页面之间进行切换导航。" +
        "支持目标：feed (推荐流) / friends (朋友) / messages (消息) / my_profile (我) / live (直播流)。"

    override fun getParameters() = listOf(
        ToolParameter(
            "target", "string",
            "Target page to navigate to. One of: ${TARGET_MAP.keys.joinToString(", ")}. " +
            "Defaults to 'feed' (the full-screen recommendation swipe feed).",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val target = params["target"]?.toString()?.trim()?.lowercase() ?: "feed"
        Log.i(TAG, "目标页面: $target")

        if (target !in TARGET_MAP) {
            return ToolResult.error("Unsupported target '$target'. Valid options: ${TARGET_MAP.keys.joinToString(", ")}")
        }

        // 确保在抖音
        val currentPkg = service.getRootInActiveWindow()?.packageName?.toString() ?: ""
        if (currentPkg !in DOUYIN_PACKAGES) {
            Log.i(TAG, "不在抖音（pkg=$currentPkg），启动抖音")
            service.openApp(DOUYIN_PKG)
            Thread.sleep(2500)
        }

        val navResult = when (target) {
            "feed" -> navigateToFeed(service)
            else   -> navigateToBottomTab(service, TARGET_MAP[target]!!)
        }
        
        if (navResult.isSuccess) {
            return ToolResult.success(ClawAppManager.getSnapshot(service))
        }
        return navResult
    }

    private fun getNodes(service: ClawAccessibilityService): List<Map<String, Any>> {
        val result = UniversalPageHandler.extract(service, "auto")
        return (result["nodes"] as? List<*>)?.filterIsInstance<Map<String, Any>>() ?: emptyList()
    }

    private fun actionAndWaitNodes(service: ClawAccessibilityService, action: () -> Unit): List<Map<String, Any>> {
        val result = UniversalPageHandler.actionAndWait(service, action)
        return (result["nodes"] as? List<*>)?.filterIsInstance<Map<String, Any>>() ?: emptyList()
    }
    // ── 导航到推荐流（全屏视频滑动模式）────────────────────────────────────

    private fun navigateToFeed(service: ClawAccessibilityService): ToolResult {
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        var nodes = getNodes(service)

        // Step 1: 已达目标态（底部导航可见 + 推荐已激活 + 非卡片模式）→ 直接完成
        if (isInSwipeFeed(nodes, screenH)) {
            Log.i(TAG, "已在推荐滑动流，无需操作")
            return ToolResult.success("已回到抖音推荐流")
        }

        // Step 2: 按返回键直到底部导航出现（最多 MAX_BACK_PRESSES 次）
        var backCount = 0
        while (!hasBottomNav(nodes, screenH) && backCount < MAX_BACK_PRESSES) {
            Log.i(TAG, "按返回键 #${backCount + 1}，等待底部导航出现")
            
            handleDiscardDialog(service, nodes)

            nodes = actionAndWaitNodes(service) {
                service.pressBack()
            }
            backCount++
        }
        
        if (!hasBottomNav(nodes, screenH)) {
            return ToolResult.error("按返回键 $MAX_BACK_PRESSES 次后仍未出现底部导航栏，无法回到推荐流")
        }
        Log.i(TAG, "底部导航已出现（共按了 $backCount 次返回键）")
        if (backCount > 0) {
            Log.i(TAG, "已通过返回键回到包含底部导航的页面")
        }

        // Step 3: 再次检查目标态，可能按返回后已回到滑动流
        if (isInSwipeFeed(nodes, screenH)) {
            Log.i(TAG, "按返回后已在推荐滑动流")
            return ToolResult.success("已回到抖音推荐流")
        }

        nodes = handleDraftContinueDialog(service, nodes)

        // Step 4: 不在首页 Tab → 点击底部「首页」
        if (!isOnHomePage(nodes, screenH)) {
            Log.i(TAG, "未在首页 Tab，点击底部「首页」")
            nodes = actionAndWaitNodes(service) {
                clickBottomTab(service, nodes, "首页", screenH)
            }
        } else {
            Log.i(TAG, "已在首页 Tab，跳过")
        }

        // Step 5: 顶部「推荐」Tab 未激活 → 点击
        if (!isRecommendActive(nodes, screenH)) {
            Log.i(TAG, "「推荐」Tab 未激活，点击")
            nodes = actionAndWaitNodes(service) {
                clickTopTab(service, nodes, "推荐", screenH)
            }
        } else {
            Log.i(TAG, "「推荐」Tab 已激活，跳过")
        }

        // Step 6: 再次检查目标态
        if (isInSwipeFeed(nodes, screenH)) {
            Log.i(TAG, "导航后已在推荐滑动流")
            return ToolResult.success("已回到抖音推荐流")
        }

        // Step 7: 有「返回推荐页」快捷按钮 → 点击
        if (clickReturnToFeedButton(service, nodes, screenH)) {
            Log.i(TAG, "点击「返回推荐页」按钮成功")
            nodes = actionAndWaitNodes(service) {}
            return ToolResult.success("已回到抖音推荐流")
        }

        // Step 8: 仍处于卡片发现模式 → 再次点击「首页」或返回退出
        if (isInCardMode(nodes)) {
            Log.i(TAG, "仍处于卡片模式，尝试点击「首页」或返回切回全屏视频流")
            nodes = actionAndWaitNodes(service) {
                clickBottomTab(service, nodes, "首页", screenH)
            }
            
            // 如果还处于卡片模式（比如刚才是在卡片模式的详情页），尝试返回键
            if (isInCardMode(nodes)) {
                Log.i(TAG, "还在卡片模式，按返回键")
                nodes = actionAndWaitNodes(service) {
                    service.pressBack()
                }
            }
        }

        return ToolResult.success("已回到抖音推荐流")
    }

    // ── 导航到底部 Tab（朋友 / 消息 / 我 / 直播）────────────────────────────

    private fun navigateToBottomTab(service: ClawAccessibilityService, target: String): ToolResult {
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        var nodes = getNodes(service)

        // 按返回键直到底部导航出现
        var backCount = 0
        while (!hasBottomNav(nodes, screenH) && backCount < MAX_BACK_PRESSES) {
            Log.i(TAG, "[$target] 按返回键 #${backCount + 1}，等待底部导航出现")
            
            handleDiscardDialog(service, nodes)

            nodes = actionAndWaitNodes(service) {
                service.pressBack()
            }
            backCount++
        }
        if (!hasBottomNav(nodes, screenH)) {
            return ToolResult.error("按返回键 $MAX_BACK_PRESSES 次后仍未出现底部导航栏，无法导航到「$target」")
        }
        if (backCount > 0) Thread.sleep(300)
        nodes = handleDraftContinueDialog(service, nodes)

        // 点击目标底部 Tab
        var ok = false
        nodes = actionAndWaitNodes(service) {
            ok = clickBottomTab(service, nodes, target, screenH)
        }
        if (!ok) return ToolResult.error("Bottom tab '$target' not found, navigation failed")

        Log.i(TAG, "已导航到「$target」页面")
        return ToolResult.success("已导航到抖音「$target」页面")
    }

    /**
     * 检查并处理“不保存返回”对话框（发布流程中退出时出现）。
     */
    private fun handleDiscardDialog(service: ClawAccessibilityService, nodes: List<Map<String, Any>>) {
        val dialogNode = findNode(nodes, "不保存返回", Region.ANY, screenH = 0)
            ?: findNode(nodes, "不保存", Region.ANY, screenH = 0)
            ?: findNode(nodes, "放弃", Region.ANY, screenH = 0)

        if (dialogNode != null) {
            val c = dialogNode["c"] as? List<*>
            if (c != null && c.size == 2) {
                val cx = (c[0] as Number).toInt()
                val cy = (c[1] as Number).toInt()
                Log.i(TAG, "检测到退出确认对话框，点击: $cx, $cy")
                UniversalPageHandler.actionAndWait(service) {
                    service.performTap(cx, cy)
                }
            }
        }
    }

    /**
     * 只处理“继续编辑作品吗？”这类草稿续编弹窗。
     */
    private fun handleDraftContinueDialog(service: ClawAccessibilityService, nodes: List<Map<String, Any>>): List<Map<String, Any>> {
        val result = DouyinPopupHandler.handleByAccessibilityRules(
            service = service,
            nodes = nodes,
            logTag = TAG,
            logContext = "NavigateTo/草稿续编弹窗",
        )
        return if (result.handled) getNodes(service) else nodes
    }

    // ── 通用空间查找方法 ──────────────────────────────────────────────────

    enum class Region { ANY, TOP, BOTTOM }

    private fun findNode(nodes: List<Map<String, Any>>, keyword: String, region: Region, screenH: Int, exactMatch: Boolean = false): Map<String, Any>? {
        return nodes.firstOrNull { node ->
            val text = (node["text"] as? String) ?: ""
            val desc = (node["desc"] as? String) ?: ""
            val isMatch = if (exactMatch) {
                text == keyword || desc == keyword
            } else {
                text.contains(keyword) || desc.contains(keyword)
            }
            if (isMatch) {
                val c = node["c"] as? List<*>
                if (c != null && c.size == 2) {
                    val cy = (c[1] as Number).toInt()
                    when (region) {
                        Region.ANY -> true
                        Region.TOP -> cy < screenH * 0.15
                        Region.BOTTOM -> cy > screenH * 0.85
                    }
                } else false
            } else false
        }
    }

    // ── 目标态：底部导航可见 + 推荐已激活 + 非卡片模式 ────────────────────

    private fun isInSwipeFeed(nodes: List<Map<String, Any>>, screenH: Int): Boolean {
        val result = hasBottomNav(nodes, screenH) && isRecommendActive(nodes, screenH) && !isInCardMode(nodes)
        Log.d(TAG, "[isInSwipeFeed] $result")
        return result
    }

    // ── 底部导航是否可见：「首页」和「我」都在屏幕底部 85% 以下 ────────

    private fun hasBottomNav(nodes: List<Map<String, Any>>, screenH: Int): Boolean {
        return findNode(nodes, "首页", Region.BOTTOM, screenH, exactMatch = true) != null &&
               findNode(nodes, "我", Region.BOTTOM, screenH, exactMatch = true) != null
    }

    // ── 点击「返回推荐页」快捷按钮 ────────────────────────────────────────

    private fun clickReturnToFeedButton(service: ClawAccessibilityService, nodes: List<Map<String, Any>>, screenH: Int): Boolean {
        val node = findNode(nodes, "返回推荐页", Region.TOP, screenH)
        if (node != null) {
            val c = node["c"] as? List<*>
            if (c != null && c.size == 2) {
                val cx = (c[0] as Number).toInt()
                val cy = (c[1] as Number).toInt()
                val ok = service.performTap(cx, cy)
                Log.i(TAG, "[返回推荐页] 点击 ($cx,$cy) ok=$ok")
                return ok
            }
        }
        Log.d(TAG, "[返回推荐页] 按钮不存在，跳过")
        return false
    }

    // ── 是否在首页 Tab：顶部能看到「推荐」节点（y < 屏幕高度 15%）──────

    private fun isOnHomePage(nodes: List<Map<String, Any>>, screenH: Int): Boolean {
        return findNode(nodes, "推荐", Region.TOP, screenH) != null
    }

    // ── 「推荐」Tab 是否激活：content-desc 包含"已选中" ────────────────

    private fun isRecommendActive(nodes: List<Map<String, Any>>, screenH: Int): Boolean {
        val node = findNode(nodes, "推荐", Region.TOP, screenH) ?: return false
        val desc = (node["desc"] as? String) ?: ""
        val text = (node["text"] as? String) ?: ""
        val isActive = desc.contains("已选中") || text.contains("已选中")
        Log.d(TAG, "[推荐] desc='$desc' 已选中=$isActive")
        return isActive
    }

    // ── 点击底部导航的指定 Tab（按 text 匹配，找底部区域节点）──────────

    private fun clickBottomTab(service: ClawAccessibilityService, nodes: List<Map<String, Any>>, tabText: String, screenH: Int): Boolean {
        val node = findNode(nodes, tabText, Region.BOTTOM, screenH, exactMatch = true)
        if (node != null) {
            val c = node["c"] as? List<*>
            if (c != null && c.size == 2) {
                val cx = (c[0] as Number).toInt()
                val cy = (c[1] as Number).toInt()
                val ok = service.performTap(cx, cy)
                Log.i(TAG, "[底部Tab] 点击「$tabText」($cx,$cy) ok=$ok")
                return ok
            }
        }
        Log.w(TAG, "[底部Tab] 未找到「$tabText」节点")
        return false
    }

    // ── 是否处于卡片浏览模式 ────────────────────────────────────────────
    // JSON 中包含 desc = "用户名XXX" 的节点数量如果 >= 2，则判定为处于卡片模式

    private fun isInCardMode(nodes: List<Map<String, Any>>): Boolean {
        val userCount = nodes.count {
            val desc = it["desc"] as? String ?: ""
            desc.startsWith("用户名") || desc.contains("用户名")
        }
        Log.d(TAG, "[isInCardMode] 检测到用户名数量: $userCount")
        return userCount >= 2
    }

    // ── 点击顶部导航的指定 Tab（按 text 匹配，找顶部区域节点）──────────

    private fun clickTopTab(service: ClawAccessibilityService, nodes: List<Map<String, Any>>, tabText: String, screenH: Int): Boolean {
        val node = findNode(nodes, tabText, Region.TOP, screenH)
        if (node != null) {
            val c = node["c"] as? List<*>
            if (c != null && c.size == 2) {
                val cx = (c[0] as Number).toInt()
                val cy = (c[1] as Number).toInt()
                val ok = service.performTap(cx, cy)
                Log.i(TAG, "[顶部Tab] 点击「$tabText」($cx,$cy) ok=$ok")
                return ok
            }
        }
        Log.w(TAG, "[顶部Tab] 未找到「$tabText」节点")
        return false
    }
}

