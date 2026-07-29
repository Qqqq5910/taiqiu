package com.apk.claw.android.apps.douyin.tools

import android.content.Intent
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.MlKitOcrUtils
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 好省推广一键发布工具。
 *
 * 跨 App 流程：
 * Phase 1: 好省 App — 搜索剧目 → 申请推广 → 选择平台/方式 → 创建推广
 * Phase 2: 系统弹窗 — 自动点击"允许"(多品牌兼容)
 * Phase 3: 意外页面检测 — 巨量星图入驻/绑定等返回错误
 * Phase 4: 抖音 App — 任务详情 → 上传视频 → 选视频 → 填描述 → 发布
 */
class PromoteDramaTool : BaseTool() {

    companion object {
        private const val TAG = "PromoteDrama"
        private const val WAIT_MS = 1000L
        private const val LONG_WAIT_MS = 2000L

        // ── 好省 App 常量 ──
        private const val HS_PKG = "com.hs.julijuwai.android"
        private const val HS_SEARCH_INPUT = "$HS_PKG:id/view"
        private const val HS_SEARCH_BUTTON = "$HS_PKG:id/searchButton"
        private const val HS_DRAMA_NAME = "$HS_PKG:id/name"
        private const val HS_APPLY_PROMOTE = "$HS_PKG:id/sqtg"
        private const val HS_DIALOG_OK = "$HS_PKG:id/ok"

        // ── 系统弹窗关键词 (多品牌兼容) ──
        private val ALLOW_KEYWORDS = listOf(
            "允许", "允许打开", "打开", "Allow", "ALLOW", "Always allow", "始终允许"
        )

        // ── 抖音侧 resource-id (任务推广流专用, 与普通发布流 ID 不同!) ──
        private const val DY_GALLERY_NEXT = "com.ss.android.ugc.aweme:id/zv3"
        private const val DY_EDIT_NEXT = "com.ss.android.ugc.aweme:id/i8d"
        private const val DY_VIDEO_ITEM = "com.ss.android.ugc.aweme:id/root_view"
    }

    override fun getName() = "dy_promote_drama"
    override fun getDisplayName() = "剧里剧外-推广剧目"

    override fun getDescriptionEN() =
        "Search for a drama task in HaoSheng (JuLiJuWai) app and publish promotion video on Douyin."

    override fun getDescriptionCN() =
        "在剧里剧外(好省)App搜索剧目任务并申请推广，然后跳转抖音发布推广视频。当用户提到'剧里剧外'、'好省'、'推广剧目'时应优先使用此工具。"

    override fun getParameters() = listOf(
        ToolParameter("drama_name", "string", "要推广的剧名", true),
        ToolParameter("description", "string", "发布时的作品描述文案", true),
        ToolParameter("platform", "string", "推广平台 (默认: 端原生)", false),
        ToolParameter("method", "string", "推广方式 (默认: 跳转发布)", false),
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val dramaName = requireString(params, "drama_name")
        val description = requireString(params, "description")
        val platform = params["platform"]?.toString() ?: "端原生"
        val method = params["method"]?.toString() ?: "跳转发布"

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "开始推广: drama=$dramaName platform=$platform method=$method")

        // ═══════════════════════════════════════════════════════════════
        // Phase 1: 好省 App 内操作
        // ═══════════════════════════════════════════════════════════════

        // 1.1 打开好省 (清除 activity 栈，确保从首页开始)
        Log.i(TAG, "[Phase1] 打开好省 App (CLEAR_TASK)")
        if (!openAppFresh(service, HS_PKG)) {
            return ToolResult.error("好省 App 未安装或无法打开")
        }
        // 等待并验证
        if (!waitForApp(service, HS_PKG)) {
            return ToolResult.error("好省 App 启动超时")
        }

        // 1.2 切到素材 Tab (App 首页加载可能需要 3-5s，用 polling 等待)
        Log.i(TAG, "[Phase1] 切换到素材 Tab")
        if (!waitAndClickByText(service, "素材", screenW, screenH, maxRetries = 5)) {
            return ToolResult.error("未找到素材 Tab")
        }
        Thread.sleep(LONG_WAIT_MS)

        // 1.3-1.5 搜索剧名
        Log.i(TAG, "[Phase1] 搜索剧名: $dramaName")
        val searchNodes = service.findNodesById(HS_SEARCH_INPUT)
        val searchNode = PageUtils.pickVisibleNode(searchNodes, screenW, screenH)
        if (searchNode == null) {
            ClawAccessibilityService.recycleNodes(searchNodes)
            return ToolResult.error("未找到搜索框")
        }
        searchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(500)
        service.setNodeText(searchNode, dramaName)
        ClawAccessibilityService.recycleNodes(searchNodes)
        Thread.sleep(500)

        // 1.6 点击搜索按钮
        if (!clickById(service, HS_SEARCH_BUTTON, screenW, screenH)) {
            return ToolResult.error("未找到搜索按钮")
        }
        Thread.sleep(LONG_WAIT_MS)

        // 1.7 在搜索结果中匹配剧名 (含滚动重试)
        Log.i(TAG, "[Phase1] 匹配搜索结果")
        var matched = false
        for (scroll in 0 until 5) {
            val nameNodes = service.findNodesById(HS_DRAMA_NAME)
            try {
                for (node in nameNodes) {
                    val text = node.text?.toString() ?: continue
                    if (text.contains(dramaName)) {
                        val b = Rect()
                        node.getBoundsInScreen(b)
                        if (b.width() > 0 && b.height() > 0) {
                            service.performTap(b.centerX(), b.centerY())
                            matched = true
                            Log.i(TAG, "匹配到剧名: $text bounds=$b")
                            break
                        }
                    }
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nameNodes)
            }
            if (matched) break
            Log.i(TAG, "第${scroll + 1}次滚动搜索")
            service.performSwipe(screenW / 2, screenH * 3 / 4, screenW / 2, screenH / 4, 500)
            Thread.sleep(WAIT_MS)
        }
        if (!matched) {
            return ToolResult.error("搜索结果中未找到剧: $dramaName")
        }
        Thread.sleep(LONG_WAIT_MS)

        // 1.8 点击申请推广
        Log.i(TAG, "[Phase1] 点击申请推广")
        if (!waitAndClickById(service, HS_APPLY_PROMOTE, screenW, screenH)) {
            return ToolResult.error("未找到申请推广按钮")
        }
        Thread.sleep(LONG_WAIT_MS)

        // 1.9 选择推广平台
        Log.i(TAG, "[Phase1] 选择推广平台: $platform")
        if (!clickByText(service, platform, screenW, screenH)) {
            return ToolResult.error("推广平台不存在: $platform")
        }
        Thread.sleep(500)

        // 1.10 选择推广方式
        Log.i(TAG, "[Phase1] 选择推广方式: $method")
        if (!clickByText(service, method, screenW, screenH)) {
            return ToolResult.error("推广方式不存在: $method")
        }
        Thread.sleep(500)

        // 1.11 点击创建推广
        Log.i(TAG, "[Phase1] 点击创建推广")
        if (!clickById(service, HS_DIALOG_OK, screenW, screenH)) {
            return ToolResult.error("未找到创建推广按钮")
        }

        // ═══════════════════════════════════════════════════════════════
        // Phase 2: 系统弹窗处理 (多品牌兼容)
        // ═══════════════════════════════════════════════════════════════
        Log.i(TAG, "[Phase2] 检测系统弹窗")
        dismissSystemDialog(service)

        // ═══════════════════════════════════════════════════════════════
        // Phase 3: 意外页面检测 (巨量星图系列)
        // ═══════════════════════════════════════════════════════════════
        Log.i(TAG, "[Phase3] 检测意外页面")
        Thread.sleep(3000)
        val errorCheck = checkForErrorPages(service)
        if (errorCheck != null) {
            return ToolResult.error(errorCheck)
        }

        // ═══════════════════════════════════════════════════════════════
        // Phase 4: 抖音 WebView — 任务要求/详情页
        // ═══════════════════════════════════════════════════════════════

        // 4.0 等待 WebView 加载（polling 替代固定 sleep）
        Log.i(TAG, "[Phase4] 等待抖音 WebView 加载")
        val foundButton = waitForWebViewButton(
            service, listOf("参与投稿", "任务详情", "上传视频")
        )
        if (foundButton == null) {
            return ToolResult.error("任务页面加载超时，未检测到操作按钮")
        }
        Log.i(TAG, "[Phase4] 检测到按钮变体: $foundButton")

        // 4.1 按钮变体分支
        // WebView 底部按钮 findNodesByText 常失败，clickBottomText 也依赖它，
        // 所以增加 tapBottomButton() 坐标回退。
        when (foundButton) {
            "参与投稿" -> {
                Log.i(TAG, "[Phase4] 走参与投稿路径")
                if (!tapBottomButton(service, "参与投稿", screenW, screenH)) {
                    return ToolResult.error("未找到参与投稿按钮")
                }

                // polling 等待弹窗或下一页面出现（网络请求可能较慢）
                val afterTap = waitForWebViewButton(
                    service,
                    listOf("确认是否参与任务", "上传视频", "暂不满足参与条件"),
                    maxRetries = 15,
                )
                Log.i(TAG, "[Phase4] 点击参与投稿后出现: $afterTap")

                when {
                    afterTap == null -> {
                        return ToolResult.error("点击参与投稿后页面无响应")
                    }
                    afterTap == "暂不满足参与条件" -> {
                        return ToolResult.error("账号暂不满足参与条件（可能是粉丝数/实名认证不足），请在抖音端手动检查")
                    }
                    afterTap == "确认是否参与任务" -> {
                        if (!handleTougaoConfirmDialog(service, screenW, screenH)) {
                            return ToolResult.error("投稿确认弹窗处理失败")
                        }
                        Log.i(TAG, "[Phase4] 等待上传视频页面")
                        if (waitForWebViewButton(service, listOf("上传视频"), maxRetries = 15) == null) {
                            return ToolResult.error("投稿确认后未能跳转到上传视频页面")
                        }
                    }
                    // afterTap == "上传视频" → 直接跳过，已在上传页面
                }
            }
            "任务详情" -> {
                Log.i(TAG, "[Phase4] 走任务详情路径")
                if (!tapBottomButton(service, "任务详情", screenW, screenH)) {
                    return ToolResult.error("未找到任务详情按钮")
                }
                Thread.sleep(LONG_WAIT_MS)
            }
            "上传视频" -> {
                Log.i(TAG, "[Phase4] 已在上传视频页面, 跳过导航")
            }
        }

        // 4.2 点击"上传视频"
        Log.i(TAG, "[Phase4] 点击上传视频")
        if (!tapBottomButton(service, "上传视频", screenW, screenH)) {
            return ToolResult.error("未找到上传视频按钮")
        }
        Thread.sleep(LONG_WAIT_MS)

        // 4.3 AI 提示弹窗检测
        dismissAiHintDialog(service, screenW, screenH)

        // 4.4 点击相册
        Log.i(TAG, "[Phase4] 点击相册")
        if (!clickById(service, DouyinResIds.PUBLISH_ALBUM_BTN_ID, screenW, screenH)) {
            if (!clickByText(service, "相册", screenW, screenH)) {
                return ToolResult.error("未找到相册按钮")
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        // 4.5 切换到视频 Tab
        Log.i(TAG, "[Phase4] 切换视频 Tab")
        if (!clickByText(service, "视频", screenW, screenH)) {
            Log.w(TAG, "未找到视频 Tab 文字")
        }
        Thread.sleep(WAIT_MS)

        // 4.6 选择第一个视频 (按位置排序取最上方)
        Log.i(TAG, "[Phase4] 选择第一个视频")
        if (!selectFirstVideoItem(service, screenW, screenH)) {
            return ToolResult.error("相册中没有可用视频")
        }
        Thread.sleep(WAIT_MS)

        // 4.7 下一步 (相册)
        Log.i(TAG, "[Phase4] 相册页下一步")
        if (!clickByText(service, "下一步", screenW, screenH)) {
            if (!clickById(service, DY_GALLERY_NEXT, screenW, screenH)) {
                return ToolResult.error("未找到相册页下一步按钮")
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        // 4.8 下一步 (编辑页) — 注意: 用 i8d 而非 sf4
        Log.i(TAG, "[Phase4] 编辑页下一步")
        if (!clickByText(service, "下一步", screenW, screenH)) {
            if (!clickById(service, DY_EDIT_NEXT, screenW, screenH)) {
                return ToolResult.error("未找到编辑页下一步按钮")
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        // 4.9 输入作品描述
        Log.i(TAG, "[Phase4] 输入描述: $description")
        val descNodes = service.findNodesById(DouyinResIds.PUBLISH_DESC_INPUT_ID)
        val descNode = PageUtils.pickVisibleNode(descNodes, screenW, screenH)
        if (descNode != null) {
            descNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            Thread.sleep(500)
            service.setNodeText(descNode, description)
            Thread.sleep(WAIT_MS)

            // 4.9a 退出编辑模式 (否则键盘遮挡发布按钮)
            Log.i(TAG, "[Phase4] 退出描述编辑模式")
            if (!clickByText(service, "完成", screenW, screenH)) {
                if (!clickById(service, DouyinResIds.PUBLISH_DESC_DONE_ID, screenW, screenH)) {
                    Log.w(TAG, "未找到完成按钮, pressBack 收起键盘")
                    service.pressBack()
                }
            }
            Thread.sleep(WAIT_MS)
        } else {
            Log.w(TAG, "未找到描述输入框")
        }
        ClawAccessibilityService.recycleNodes(descNodes)

        // 4.10 点击发布 (测试阶段暂不执行)
        // TODO: 测试完成后取消注释
//        Log.i(TAG, "[Phase4] 点击发布")
//        if (!clickByText(service, "发布", screenW, screenH)) {
//            if (!clickById(service, DouyinResIds.PUBLISH_FINAL_BTN_ID, screenW, screenH)) {
//                return ToolResult.error("未找到发布按钮")
//            }
//        }

        Log.i(TAG, "推广流程测试完成 (未点击发布): $dramaName")
        return ToolResult.success("推广流程测试完成 (未点击发布): $dramaName")
    }

    // ═══════════════════════════════════════════════════════════════════
    // 私有辅助方法
    // ═══════════════════════════════════════════════════════════════════

    /**
     * 以 CLEAR_TASK 方式打开 App，确保 activity 栈被清除，从主 Activity 开始。
     * 避免恢复到上次离开的子页面导致流程失败。
     */
    private fun openAppFresh(service: ClawAccessibilityService, packageName: String): Boolean {
        try {
            val pm = service.packageManager
            val intent = pm.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
            service.startActivity(intent)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "openAppFresh failed: ${e.message}")
            return false
        }
    }

    /**
     * 等待目标 App 进入前台，最多重试 [maxRetries] 次。
     */
    private fun waitForApp(
        service: ClawAccessibilityService,
        packageName: String,
        maxRetries: Int = 5,
    ): Boolean {
        for (i in 0 until maxRetries) {
            Thread.sleep(WAIT_MS)
            val root = service.rootInActiveWindow
            if (root?.packageName?.toString() == packageName) return true
        }
        return false
    }

    /**
     * 等待节点出现后通过 resource-id 点击，最多重试 3 次。
     */
    private fun waitAndClickById(
        service: ClawAccessibilityService,
        id: String,
        screenW: Int,
        screenH: Int,
        maxRetries: Int = 3,
    ): Boolean {
        for (i in 0 until maxRetries) {
            if (clickById(service, id, screenW, screenH)) return true
            Thread.sleep(WAIT_MS)
        }
        return false
    }

    /**
     * 等待文字节点出现后点击，最多重试 3 次。
     */
    private fun waitAndClickByText(
        service: ClawAccessibilityService,
        text: String,
        screenW: Int,
        screenH: Int,
        maxRetries: Int = 3,
    ): Boolean {
        for (i in 0 until maxRetries) {
            if (clickByText(service, text, screenW, screenH)) return true
            Thread.sleep(WAIT_MS)
        }
        return false
    }

    /**
     * 通过 resource-id 查找可见节点并点击。
     * 使用 clickNode 自动处理不可点击子节点 → clickable 父节点的遍历。
     */
    private fun clickById(
        service: ClawAccessibilityService,
        id: String,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        val nodes = service.findNodesById(id)
        return try {
            val node = PageUtils.pickVisibleNode(nodes, screenW, screenH)
            if (node != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                val ok = service.clickNode(node)
                Log.d(TAG, "clickById: id=$id ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 通过文本查找可见节点并点击 (部分匹配)。
     * 使用 clickNode 而非 performTap，可自动向上遍历找到 clickable 的父节点，
     * 解决 Tab 栏等场景下 TextView 不可点击但父容器可点击的问题。
     */
    private fun clickByText(
        service: ClawAccessibilityService,
        text: String,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        val nodes = service.findNodesByText(text)
        return try {
            val node = PageUtils.pickVisibleNode(nodes, screenW, screenH)
            if (node != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                val ok = service.clickNode(node)
                Log.d(TAG, "clickByText: text=$text ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 点击屏幕底部 20% 区域内的文字匹配节点。
     * 用于 "任务详情" 页面有两个同名元素时选取底部按钮。
     */
    @Suppress("SameParameterValue")
    private fun clickBottomText(
        service: ClawAccessibilityService,
        text: String,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        val nodes = service.findNodesByText(text)
        return try {
            val threshold = screenH * 0.8
            var target: AccessibilityNodeInfo? = null
            var maxY = -1
            for (node in nodes) {
                val b = Rect()
                node.getBoundsInScreen(b)
                if (b.centerY() > threshold && b.centerY() > maxY) {
                    maxY = b.centerY()
                    target = node
                }
            }
            if (target != null) {
                val b = Rect()
                target.getBoundsInScreen(b)
                val ok = service.performTap(b.centerX(), b.centerY())
                Log.d(TAG, "clickBottomText: text=$text ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * WebView 元素点击（两层回退）：
     * Layer 1: DFS 遍历 + ACTION_CLICK (快速、无截图开销)
     * Layer 2: OCR 截图定位 + shellTap (兜底，处理 DFS 完全找不到节点的情况)
     */
    private fun webViewClick(
        service: ClawAccessibilityService,
        text: String,
        screenW: Int,
        screenH: Int,
        boundsConstraint: Rect? = null,
    ): Boolean {
        // Layer 1: DFS 遍历 + ACTION_CLICK
        if (service.clickByTextDFS(text, boundsConstraint)) {
            Log.i(TAG, "webViewClick: DFS成功 text=$text")
            return true
        }
        // Layer 2: OCR 截图 + shellTap
        val bitmap = service.takeScreenshot(2000L, 0) ?: run {
            Log.w(TAG, "webViewClick: 截图失败")
            return false
        }
        try {
            val bitmapW = bitmap.width
            val bitmapH = bitmap.height
            val (tapX, tapY) = if (boundsConstraint != null) {
                val hits = MlKitOcrUtils.recognizeText(bitmap)
                val hit = hits.firstOrNull { h ->
                    h.text.contains(text) && h.boundingBox != null &&
                    boundsConstraint.contains(
                        (h.boundingBox.centerX().toLong() * screenW / bitmapW).toInt(),
                        (h.boundingBox.centerY().toLong() * screenH / bitmapH).toInt()
                    )
                } ?: run {
                    Log.w(TAG, "webViewClick: OCR未在约束区域找到 '$text'")
                    return false
                }
                Pair(
                    (hit.boundingBox!!.centerX().toLong() * screenW / bitmapW).toInt(),
                    (hit.boundingBox!!.centerY().toLong() * screenH / bitmapH).toInt()
                )
            } else {
                val rect = MlKitOcrUtils.findText(bitmap, text) ?: run {
                    Log.w(TAG, "webViewClick: OCR未找到 '$text'")
                    return false
                }
                Pair(
                    (rect.centerX().toLong() * screenW / bitmapW).toInt(),
                    (rect.centerY().toLong() * screenH / bitmapH).toInt()
                )
            }
            val ok = service.performTap(tapX, tapY, 150)
            Log.i(TAG, "webViewClick: OCR+performTap text=$text ok=$ok tap=($tapX,$tapY)")
            return ok
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * 点击 WebView 底部按钮：先尝试节点搜索，失败后回退到坐标点击。
     *
     * WebView 内 H5 渲染的按钮常不被 findNodesByText 索引到，
     * 但底部操作按钮在 Douyin 任务页固定于屏幕底部（约 90%-97% 高度处）。
     */
    private fun tapBottomButton(
        service: ClawAccessibilityService,
        text: String,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        // 优先: 通过节点搜索点击
        if (clickBottomText(service, text, screenW, screenH)) {
            Log.i(TAG, "tapBottomButton: 节点点击成功 text=$text")
            return true
        }
        // 回退: webViewClick (DFS ACTION_CLICK 主 + OCR/shellTap 兜底)
        // 限制点击底部 80%-100% 区域，避免误点同名文本
        val bottomArea = Rect(0, (screenH * 0.8).toInt(), screenW, screenH)
        val ok = webViewClick(service, text, screenW, screenH, bottomArea)
        Log.i(TAG, "tapBottomButton: webViewClick回退 text=$text ok=$ok")
        return ok
    }

    /**
     * 选择相册中位置最靠上的视频项 (不用 pickVisibleNode, 因为所有项面积相同)。
     */
    private fun selectFirstVideoItem(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        val nodes = service.findNodesById(DY_VIDEO_ITEM)
        return try {
            val screen = Rect(0, 0, screenW, screenH)
            var topNode: AccessibilityNodeInfo? = null
            var minTop = Int.MAX_VALUE
            for (node in nodes) {
                val b = Rect()
                node.getBoundsInScreen(b)
                if (b.width() <= 0 || b.height() <= 0) continue
                val overlap = Rect(b)
                if (!overlap.intersect(screen)) continue
                if (b.top < minTop) {
                    minTop = b.top
                    topNode = node
                }
            }
            if (topNode != null) {
                val b = Rect()
                topNode.getBoundsInScreen(b)
                val ok = service.performTap(b.centerX(), b.centerY())
                Log.d(TAG, "selectFirstVideo: ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 自动点击系统弹窗中的"允许"按钮 (覆盖小米/华为/OPPO/vivo/三星等)。
     */
    private fun dismissSystemDialog(service: ClawAccessibilityService) {
        for (attempt in 0 until 3) {
            Thread.sleep(WAIT_MS)
            for (keyword in ALLOW_KEYWORDS) {
                val nodes = service.findNodesByText(keyword)
                try {
                    for (node in nodes) {
                        val text = node.text?.toString()?.trim() ?: continue
                        if (text == keyword) {
                            val clicked = service.clickNode(node)
                            Log.i(TAG, "系统弹窗: 点击\"$text\" ${if (clicked) "成功" else "失败"}")
                            if (clicked) return
                        }
                    }
                } finally {
                    ClawAccessibilityService.recycleNodes(nodes)
                }
            }
        }
        Log.i(TAG, "未检测到系统弹窗, 静默通过")
    }

    /**
     * 检测屏幕上是否存在指定文本（兼容 WebView 内容）。
     * 先用 findNodesByText，不可用时回退到 getScreenSummary。
     */
    private fun hasTextOnScreen(service: ClawAccessibilityService, text: String): Boolean {
        val nodes = service.findNodesByText(text)
        val found = nodes.isNotEmpty()
        ClawAccessibilityService.recycleNodes(nodes)
        if (found) return true
        val summary = service.getScreenSummary() ?: ""
        return summary.contains(text)
    }

    /**
     * 检测巨量星图入驻/绑定等意外页面。
     * @return 错误信息，正常则返回 null
     */
    private fun checkForErrorPages(service: ClawAccessibilityService): String? {
        fun hasText(text: String): Boolean = hasTextOnScreen(service, text)

        if (hasText("欢迎入驻巨量星图")) {
            return "需要先完成巨量星图入驻，请手动操作后重试"
        }
        if (hasText("账号绑定授权")) {
            return "需要先完成账号绑定授权，请手动操作后重试"
        }
        if (hasText("服务条款")) {
            return "需要先同意巨量星图服务条款，请手动操作后重试"
        }
        return null
    }

    /**
     * 轮询等待 WebView 中出现指定文本之一。
     *
     * 先尝试 findNodesByText（原生节点优先），如果找不到则回退到
     * getScreenSummary() 全屏文本检测（能读到 WebView 内 H5 渲染的文本）。
     *
     * @return 第一个被找到的文本，或 null（超时）
     */
    private fun waitForWebViewButton(
        service: ClawAccessibilityService,
        texts: List<String>,
        maxRetries: Int = 10,
    ): String? {
        for (i in 0 until maxRetries) {
            Thread.sleep(WAIT_MS)
            // 优先: accessibility API 直接搜索
            for (text in texts) {
                val nodes = service.findNodesByText(text)
                try {
                    if (nodes.isNotEmpty()) {
                        Log.i(TAG, "WebView 已加载(节点), 找到: $text (第${i + 1}次)")
                        return text
                    }
                } finally {
                    ClawAccessibilityService.recycleNodes(nodes)
                }
            }
            // 回退: getScreenSummary 能遍历 WebView 内部 H5 文本
            val summary = service.getScreenSummary() ?: ""
            for (text in texts) {
                if (summary.contains(text)) {
                    Log.i(TAG, "WebView 已加载(摘要), 找到: $text (第${i + 1}次)")
                    return text
                }
            }
            Log.d(TAG, "等待 WebView 加载... (${i + 1}/$maxRetries)")
        }
        return null
    }

    /**
     * 处理"确认是否参与任务"弹窗：勾选 checkbox → 点击弹窗内"参与投稿"。
     *
     * 弹窗在 WebView 内部渲染，findNodesByText 不可靠，需要坐标回退。
     * 弹窗布局（1080x2392 屏幕）：
     *   Dialog        [135,604][945,1510]
     *   Checkbox      [382,1158][697,1206]  ≈ screenH*0.494
     *   "参与投稿"按钮 [540,1372][945,1510]  ≈ center(743, 1441) = (screenW*0.688, screenH*0.602)
     */
    private fun handleTougaoConfirmDialog(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
    ): Boolean {
        Log.i(TAG, "处理投稿确认弹窗")

        // Step 1: 勾选 "已阅读并同意" checkbox (DFS + OCR/shellTap 兜底)
        if (!webViewClick(service, "已阅读并同意", screenW, screenH)) {
            Log.w(TAG, "checkbox 点击失败")
        }
        Thread.sleep(500)

        // Step 2: 点击弹窗内 "参与投稿" 按钮
        // boundsConstraint 限制在屏幕上方 80%，避免误点底部同名按钮
        val dialogArea = Rect(0, 0, screenW, (screenH * 0.8).toInt())
        if (!webViewClick(service, "参与投稿", screenW, screenH, dialogArea)) {
            Log.w(TAG, "弹窗参与投稿按钮点击失败")
            return false
        }
        Thread.sleep(LONG_WAIT_MS)
        return true
    }

    /**
     * 检测"暂不满足参与条件"弹窗。
     * @return 错误信息，正常则返回 null
     */
    private fun checkConditionsNotMet(service: ClawAccessibilityService): String? {
        if (!hasTextOnScreen(service, "暂不满足参与条件")) return null
        return "账号暂不满足参与条件（可能是粉丝数/实名认证不足），请在抖音端手动检查"
    }

    /**
     * 检测并关闭 AI 内容提示弹窗。
     */
    private fun dismissAiHintDialog(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
    ) {
        if (!hasTextOnScreen(service, "重要提示")) return

        Log.i(TAG, "检测到 AI 提示弹窗, 关闭中")
        clickByText(service, "不再提示", screenW, screenH)
        Thread.sleep(500)
        clickByText(service, "我知道了", screenW, screenH)
        Thread.sleep(WAIT_MS)
    }
}
