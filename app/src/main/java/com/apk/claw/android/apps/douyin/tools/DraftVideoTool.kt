package com.apk.claw.android.apps.douyin.tools

import android.util.Log
import com.apk.claw.android.apps.douyin.appendPopupBlockHint
import com.apk.claw.android.apps.douyin.popupBlockedError
import com.apk.claw.android.apps.douyin.utils.DouyinWaitUtils
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.UiWaitUtils

/**
 * 抖音视频预发布工具（点击+号，从相册选视频，填充标题/描述/Hashtag/POI 后停留在草稿页，通知用户验证并手动发布）
 *
 * 每个步骤模式对标 u2：
 *   node = UiWaitUtils.waitForFirstVisibleNode(...)       // 等待并返回第一个可见节点副本
 *   service.clickNode(node)                               // d.click() — 点击
 *   node.recycle()                                        // 回收
 *
 * 流程：
 * 0. 确保前台是抖音 App
 * 1. 导航到“我”页
 * 2. 点击 "+" (优先 desc="拍摄，按钮"，失败后通过底部“首页”定位中心兜底)
 * 2.5 等待 "相机" 确认进入拍摄页（默认相机权限已授权）
 * 3. 点击 "相机" → 等待 "美颜" 确认拍摄模式
 * 4. 点击 "视频" Tab
 * 5. 点击 "相册" 入口 → 等待 "所有照片"（默认相册权限已授权）
 * 6. 点击 "视频" Tab 筛选视频
 * 7. 选择第一个视频 (desc=", 未选中")
 * 8. 等待并点击 "下一步" 进入编辑页
 * 8.5 等待 "选择音乐" 确认编辑页
 * 9. 点击 "下一步" → 确认进入发布信息编辑页 (EditText+添加标题)
 * 10. 填写标题和作品描述（描述末行含 # 分割的 Hashtags）
 * 11. POI 搜索和挂载
 */
class DraftVideoTool : BaseTool() {

    companion object {
        private const val TAG = "DraftVideo"
        private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"
    }

    override fun getName() = "draft_video"
    override fun getDisplayName() = "抖音视频预发布（内部）"

    override fun getDescriptionEN() = 
        "Draft a video in Douyin: tap '+' → select video from album → fill optional title, required description, optional hashtags, and POI → stay on the draft screen for user review and manual publish. " +
        "Required parameter: description. Optional parameters: title, hashtags, poi_name."

    override fun getDescriptionCN() = 
        "在抖音内点击+号，从相册选取视频后，自动填充可选标题、作品描述、可选 Hashtag 并检索挂载 POI 地点。完成后停留在草稿编辑页，通知用户验证并手动点击发布。" +
        "参数：description (必填，作品描述正文), hashtags (可选，#标签文本), title (可选，作品标题), poi_name (可选，挂载地点)。"

    override fun getParameters() = listOf(
        ToolParameter("title", "string", "作品标题，可选；若页面只有一个描述输入框，会与 description 和 hashtags 合并后填入", false),
        ToolParameter("description", "string", "作品描述正文，不包含 Hashtag", true),
        ToolParameter("hashtags", "string", "Hashtag 标签文本，可选，如 '#美食 #探店'", false),
        ToolParameter("poi_name", "string", "待挂载的 POI 地点信息，如 '茶百道(南锣鼓巷店)'", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val title = optionalString(params, "title", "").trim()
        val rawDescription = requireString(params, "description").trim()
        val hashtags = optionalString(params, "hashtags", "").trim()
        val description = buildDescriptionWithHashtags(rawDescription, hashtags)
        val poi = optionalString(params, "poi_name", "").trim()

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "开始 KOC 自动填充发布流: title=$title, desc=$description, poi=$poi")

        // 确保前台是抖音
        val currentPkg = service.getRootInActiveWindow()?.packageName?.toString() ?: ""
        if (currentPkg != DOUYIN_PKG) {
            Log.i(TAG, "当前前台非抖音 (pkg=$currentPkg)，启动抖音")
            service.openApp(DOUYIN_PKG)
            Thread.sleep(2500)
        }

        // Step 1: 导航到“我”页；该页底部拍摄入口固定显示，避免推荐流样式变化导致误点。
        Log.i(TAG, "[Step 1] 导航到'我'页")
        val navTool = NavigateToTool()
        val navRes = navTool.execute(mapOf("target" to "my_profile"))
        if (!navRes.isSuccess) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "DraftVideo/导航到我页")
            Log.i(TAG, "导航失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}")
            val retryNavRes = if (healResult.handled) navTool.execute(mapOf("target" to "my_profile")) else navRes
            if (!retryNavRes.isSuccess) {
                return popupBlockedError("导航到'我'页失败: ${retryNavRes.error}")
            }
        }

        val entryPopupHeal = DouyinWaitUtils.dismissPopupsByVlm(
            logTag = TAG,
            logContext = "DraftVideo/进入抖音后检查遮挡弹窗",
            maxSteps = 1,
        )
        if (entryPopupHeal.handled) {
            Log.i(TAG, "进入抖音后检测到遮挡弹窗并已处理: status=${entryPopupHeal.status}")
            val retryNavRes = navTool.execute(mapOf("target" to "my_profile"))
            if (!retryNavRes.isSuccess) {
                return popupBlockedError("处理进入抖音弹窗后，重新导航到'我'页失败: ${retryNavRes.error}")
            }
        }

        // ── Step 2: 点击 + 号按钮 ──
        Log.i(TAG, "[Step 2] 点击 [+] 按钮 (优先 desc='拍摄，按钮'，失败后通过底部'首页'定位中心兜底)")
        val shootEntry = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "我页-拍摄按钮", screenW = screenW, screenH = screenH) {
            service.findNodesByContentDescription("拍摄，按钮", MatchMode.EXACT)
        }

        var clickSuccess = false
        if (shootEntry != null) {
            try {
                clickSuccess = service.clickNode(shootEntry)
            } finally {
                shootEntry.recycle()
            }
        }

        if (!clickSuccess) {
            Log.i(TAG, "[Step 2 兜底] 未通过 desc='拍摄，按钮' 点击成功，尝试基于底部'首页'位置盲点中心")
            clickSuccess = findAndClickShootButtonFallback(service, screenW, screenH)
        }

        if (!clickSuccess) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "DraftVideo/点击拍摄入口")
            Log.i(TAG, "点击拍摄入口失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}")
            if (healResult.handled) {
                val retryShootEntry = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "我页-拍摄按钮-弹窗自愈后重试", screenW = screenW, screenH = screenH) {
                    service.findNodesByContentDescription("拍摄，按钮", MatchMode.EXACT)
                }
                if (retryShootEntry != null) {
                    try {
                        clickSuccess = service.clickNode(retryShootEntry)
                    } finally {
                        retryShootEntry.recycle()
                    }
                }
                if (!clickSuccess) {
                    clickSuccess = findAndClickShootButtonFallback(service, screenW, screenH)
                }
            }
        }

        if (!clickSuccess) {
            return popupBlockedError("导航到'我'页后未能点击拍摄入口：未找到或未能点击 desc='拍摄，按钮'，且无法通过底部'首页'节点推算中间 [+] 坐标。当前页面可能被弹窗遮挡，LLM 应先识别并处理弹窗后重试")
        }

        // Step 2.5: 等待拍摄页标志；抖音权限已前置校验，这里主要防止青少年/更新/广告等弹窗遮挡主流程。
        UiWaitUtils.humanSleep(0.7, 0.2)
        val cameraTab = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 3000L, desc = "拍摄页-相机", screenW = screenW, screenH = screenH) {
            service.findNodesByText("相机", MatchMode.EXACT)
        } ?: return popupBlockedError("未检测到拍摄页标志 '相机'，可能没有进入拍摄页")

        // ── Step 3: 点击 "相机" tab ──
        Log.i(TAG, "[Step 3] 点击 '相机' 进入到拍摄tab")
        try {
            service.clickNode(cameraTab)
        } finally {
            cameraTab.recycle()
        }
        if (!UiWaitUtils.waitForNode(timeoutMs = 5000L, desc = "拍摄页-相册", screenW = screenW, screenH = screenH) {
                service.findNodesByText("相册", MatchMode.EXACT)
            }) {
            return popupBlockedError("点击 '相机' 后未检测到 '相册'，未进入拍摄 tab 页")
        }

        // ── Step 4: 等待并点击 "视频" Tab ──
        Log.i(TAG, "[Step 4] 等待并点击 '视频' Tab")
        val videoTab = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "拍摄页-视频Tab", screenW = screenW, screenH = screenH) {
            service.findNodesByText("视频", MatchMode.EXACT)
        } ?: return popupBlockedError("未找到 '视频' Tab")
        try {
            service.clickNode(videoTab)
        } finally {
            videoTab.recycle()
        }

        // 视频→相册之间添加拟人延迟
        UiWaitUtils.humanSleep(0.7, 0.2)

        // ── Step 5: 等待并点击 "相册" 入口 ──
        Log.i(TAG, "[Step 5] 等待并点击 '相册' 入口")
        val albumEntry = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "拍摄页-相册入口", screenW = screenW, screenH = screenH) {
            service.findNodesByText("相册", MatchMode.EXACT)
        } ?: return popupBlockedError("未找到 '相册' 按钮")
        try {
            service.clickNode(albumEntry)
        } finally {
            albumEntry.recycle()
        }

        // Step 5.5: 等待相册页；抖音权限已前置校验，这里主要防止青少年/更新/广告等弹窗遮挡主流程。
        if (!UiWaitUtils.waitForNode(timeoutMs = 15000L, desc = "相册页-所有照片", screenW = screenW, screenH = screenH) {
                service.findNodesByText("所有照片", MatchMode.EXACT)
            }) {
            return popupBlockedError("未进入相册，未找到 '所有照片'")
        }

        // ── Step 6: 等待并点击 "视频" Tab 筛选视频 ──
        Log.i(TAG, "[Step 6] 等待并点击 '视频' Tab 筛选")
        val videoFilterTab = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "相册页-视频Tab", screenW = screenW, screenH = screenH) {
            service.findNodesByText("视频", MatchMode.EXACT)
        }
        if (videoFilterTab != null) {
            try {
                service.clickNode(videoFilterTab)
            } finally {
                videoFilterTab.recycle()
            }
        } else {
            Log.i(TAG, "未找到 '视频' Tab，可能已在视频标签页")
        }

        UiWaitUtils.humanSleep(0.7, 0.2)
        // ── Step 7: 等待并选择第一个视频 (desc=", 未选中") ──
        Log.i(TAG, "[Step 7] 等待并选择第一个视频 (desc=', 未选中')")
        val firstVideo = UiWaitUtils.waitForFirstVisibleNode(
            timeoutMs = 8000L,
            desc = "相册页-第一个未选中视频",
            screenW = screenW,
            screenH = screenH
        ) {
            service.findNodesByContentDescription(", 未选中", MatchMode.CONTAINS)
        } ?: return popupBlockedError("未找到第一个视频 (desc=', 未选中')，可能相册中没有可选视频，或页面被弹窗遮挡")
        try {
            service.clickNode(firstVideo)
        } finally {
            firstVideo.recycle()
        }

        // Step 8: 等待并点击 "下一步" 进入编辑页
        val nextAfterSelect = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 8000L, desc = "选视频后-下一步", screenW = screenW, screenH = screenH) {
            service.findNodesByText("下一步", MatchMode.EXACT)
        } ?: return popupBlockedError("选中视频后未检测到 '下一步' 按钮")
        try {
            service.clickNode(nextAfterSelect)
        } finally {
            nextAfterSelect.recycle()
        }

        // Step 8.5: 等待导入完成并进入视频编辑页
        val editPageError = waitForEditPageAfterAlbumNext(service, screenW, screenH)
        if (editPageError != null) {
            return ToolResult.error(editPageError)
        }

        // ── Step 9: 点击 "下一步" 进入发布信息编辑页 ──
        Log.i(TAG, "[Step 9] 等待并点击 '下一步' 进入发布信息编辑页")
        val nextToPublish = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "编辑页-下一步", screenW = screenW, screenH = screenH) {
            service.findNodesByText("下一步", MatchMode.EXACT)
        } ?: return popupBlockedError("编辑页未检测到 '下一步' 按钮")
        try {
            service.clickNode(nextToPublish)
        } finally {
            nextToPublish.recycle()
        }

        // 确认进入发布信息编辑页: 通过作品描述输入框查找；部分抖音版本没有独立标题输入框。
        val descNode = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 15000L, desc = "发布信息编辑页-添加作品描述", screenW = screenW, screenH = screenH) {
            service.findEditTextByHint("添加作品描述..", MatchMode.EXACT)
        } ?: return popupBlockedError("未进入发布信息编辑页，未找到 '添加作品描述..' 输入框")

        // Step 10: 填写作品标题和作品描述
        Log.i(TAG, "[Step 10] 填写标题和描述")
        try {
            if (title.isBlank()) {
                service.setNodeText(descNode, description)
                Log.i(TAG, "[Step 10.1] 标题为空，仅填入描述")
            } else {
                val titleNodes = service.findEditTextByHint("添加标题", MatchMode.EXACT)
                try {
                    val titleNode = titleNodes.firstOrNull { it.isVisibleToUser }
                    if (titleNode != null) {
                        service.setNodeText(titleNode, title)
                        UiWaitUtils.humanSleep(0.7, 0.2)
                        service.setNodeText(descNode, description)
                        Log.i(TAG, "[Step 10.1] 新版本双输入框，标题和描述已填入")
                    } else {
                        val descText = listOf(title, description).filter { it.isNotBlank() }.joinToString("\n")
                        service.setNodeText(descNode, descText)
                        Log.i(TAG, "[Step 10.1] 旧版本单描述输入框，标题和描述已合并填入")
                    }
                } finally {
                    ClawAccessibilityService.recycleNodes(titleNodes)
                }
            }
            UiWaitUtils.humanSleep(0.7, 0.2)
        } finally {
            descNode.recycle()
        }

        // Step 11: POI 地点挂载
        if (poi.isNotBlank()) {
            attachPoiLocation(service, poi, screenW, screenH)?.let { error ->
                return popupBlockedError(error)
            }
        }

        Log.i(TAG, "[完成] KOC 视频素材填充成功！安全保留在发布配置草稿页面，待用户验证后手动发布。")
        return ToolResult.success(mapOf(
            "status" to "draft_ready",
            "title" to title,
            "message" to "KOC 视频及标签填充成功！已进入草稿状态，请告知 KOC 客户预览确认后，手动点击【发布】按钮完成作品发布。",
            "description" to rawDescription,
            "hashtags" to hashtags,
            "published_description" to description,
            "poi_name" to poi
        ))
    }

    private fun buildDescriptionWithHashtags(description: String, hashtags: String): String {
        return listOf(description.trim(), hashtags.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    @Suppress("UNREACHABLE_CODE")
    private fun attachPoiLocation(service: ClawAccessibilityService, poi: String, screenW: Int, screenH: Int): String? {
        Log.i(TAG, "[Step 11] 开始 POI 搜索和挂载: poi=$poi")

        val poiEntry = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "发布信息页-选择地点", screenW = screenW, screenH = screenH) {
            service.findNodesByText("选择地点", MatchMode.EXACT)
        } ?: return "未找到 '选择地点' 入口"
        try {
            service.clickNode(poiEntry)
            UiWaitUtils.humanSleep(0.7, 0.2)
        } finally {
            poiEntry.recycle()
        }

        var searchNode: AccessibilityNodeInfo? = null
        val waitResult = DouyinWaitUtils.waitForFirstVisibleNodeWithPopupRecovery(
            service = service,
            timeoutMs = 8000L,
            desc = "添加位置页-搜索框",
            logTag = TAG,
            screenW = screenW,
            screenH = screenH,
        ) { service.findEditTextByHint("搜索位置", MatchMode.EXACT) }
        if (waitResult.node != null) {
            searchNode = waitResult.node
        } else if (waitResult.popupHandled) {
            Log.i(TAG, "等待搜索框未命中但处理过弹窗，重新点击 '选择地点' 后再等待搜索框")
            val retryPoiEntry = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "发布信息页-选择地点-弹窗处理后重试", screenW = screenW, screenH = screenH) {
                service.findNodesByText("选择地点", MatchMode.EXACT)
            }
            if (retryPoiEntry != null) {
                try {
                    service.clickNode(retryPoiEntry)
                } finally {
                    retryPoiEntry.recycle()
                }
                val retryWaitResult = DouyinWaitUtils.waitForFirstVisibleNodeWithPopupRecovery(
                    service = service,
                    timeoutMs = 8000L,
                    desc = "添加位置页-搜索框-重新点击选择地点后",
                    logTag = TAG,
                    screenW = screenW,
                    screenH = screenH,
                ) { service.findEditTextByHint("搜索位置", MatchMode.EXACT) }
                searchNode = retryWaitResult.node
            }
        } else {
            Log.w(TAG, "等待添加位置页搜索框超时，未处理到弹窗")
        }
        if (searchNode == null) {
            return "未进入添加位置页面，未找到 '搜索位置' 输入框"
        }
        try {
            service.setNodeText(searchNode, poi)
            UiWaitUtils.humanSleep(0.7, 0.2)
            Log.i(TAG, "[Step 11.3] POI 关键词已输入: $poi")
        } finally {
            searchNode.recycle()
        }

        UiWaitUtils.humanSleep(1.5, 0.3)

        if (!clickFirstPoiSearchResult(service)) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "DraftVideo/POI搜索结果点击")
            Log.i(TAG, "POI搜索结果失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}, steps=${healResult.attemptedSteps}")
            if (!healResult.handled) {
                return "POI 搜索结果中未找到可点击的第一个结果"
            }
            UiWaitUtils.humanSleep(0.7, 0.2)
            if (!clickFirstPoiSearchResult(service)) {
                return "POI 搜索结果中未找到可点击的第一个结果"
            }
        }

        Log.i(TAG, "[Step 11] POI 挂载完成: $poi")
        return null
    }

    /**
     * 相册点击下一步后等待进入视频编辑页：
     * 1. 先等待 "选择音乐" 最多 60 秒；如果已进入编辑页，直接继续后续步骤。
     * 2. 若 60 秒内未进入编辑页，再等待 "正在导入" 最多 8 秒，判断是否卡在视频导入弹窗。
     * 3. 如果检测到 "正在导入"，最多等待 3 分钟直到弹窗消失；超时则认为导入失败。
     * 4. 导入弹窗消失后，或未检测到导入弹窗时，再等待 "选择音乐" 最多 60 秒，最终确认是否进入编辑页。
     */
    private fun waitForEditPageAfterAlbumNext(service: ClawAccessibilityService, screenW: Int, screenH: Int): String? {
        Log.i(TAG, "[Step 8.5] 等待进入视频编辑页或视频导入完成")

        if (UiWaitUtils.waitForNode(timeoutMs = 60000L, desc = "编辑页-选择音乐-快速检测", screenW = screenW, screenH = screenH) {
                service.findNodesByText("选择音乐", MatchMode.EXACT)
            }) {
            return null
        }

        val importingVisible = UiWaitUtils.waitForNode(timeoutMs = 8000L, desc = "正在导入", screenW = screenW, screenH = screenH) {
            service.findNodesByText("正在导入", MatchMode.EXACT)
        }
        if (importingVisible) {
            Log.i(TAG, "检测到 '正在导入'，等待导入弹窗消失")
            val deadline = System.currentTimeMillis() + 180000L
            var importingGone = false
            while (System.currentTimeMillis() < deadline) {
                val importingNodes = service.findNodesByText("正在导入", MatchMode.EXACT)
                val stillImporting = try {
                    importingNodes.any { it.isVisibleToUser }
                } finally {
                    ClawAccessibilityService.recycleNodes(importingNodes)
                }

                if (!stillImporting) {
                    importingGone = true
                    break
                }

                try {
                    Thread.sleep(500L)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    Log.w(TAG, "等待 '正在导入' 消失时被中断")
                    return "等待视频导入完成时被中断，未能进入视频编辑页".appendPopupBlockHint()
                }
            }

            if (!importingGone) {
                Log.w(TAG, "'正在导入' 超过 180000ms 仍未消失")
                return "视频导入超时：'正在导入' 弹窗超过 3 分钟仍未消失，未能进入视频编辑页。请确认视频文件是否过大或导入卡住；如果有其它弹窗遮挡，先处理".appendPopupBlockHint()
            }
            Log.i(TAG, "'正在导入' 已消失，继续等待编辑页加载")
        } else {
            Log.i(TAG, "未检测到 '正在导入'，继续等待编辑页加载")
        }

        val editPageVisible = UiWaitUtils.waitForNode(timeoutMs = 60000L, desc = "编辑页-选择音乐-导入后", screenW = screenW, screenH = screenH) {
            service.findNodesByText("选择音乐", MatchMode.EXACT)
        }
        return if (editPageVisible) {
            null
        } else {
            "未进入视频编辑页：等待后仍未找到 '选择音乐'".appendPopupBlockHint()
        }
    }

    /**
     * 点击 POI 搜索结果列表的第一个条目；仅负责当前页面结构点击，不做弹窗判断。
     */
    private fun clickFirstPoiSearchResult(service: ClawAccessibilityService): Boolean {
        val root = service.getRootInActiveWindow() ?: run {
            Log.w(TAG, "getRootInActiveWindow 返回 null")
            return false
        }
        var recyclerNode: AccessibilityNodeInfo? = null
        var firstResult: AccessibilityNodeInfo? = null
        return try {
            recyclerNode = findFirstRecyclerViewAfterEditText(root)
            if (recyclerNode == null) {
                Log.w(TAG, "未找到搜索输入框下方的搜索结果 RecyclerView")
                return false
            }
            firstResult = recyclerNode.getChild(0)
            if (firstResult == null) {
                Log.w(TAG, "搜索结果为空: RecyclerView 无子节点")
                return false
            }
            val clicked = service.clickNode(firstResult)
            if (clicked) Log.i(TAG, "[Step 11.5] 已点击第一个搜索结果")
            clicked
        } finally {
            firstResult?.recycle()
            recyclerNode?.recycle()
            root.recycle()
        }
    }

    /**
     * 按前序遍历无障碍节点树，返回搜索输入框之后的第一个 RecyclerView。
     */
    private fun findFirstRecyclerViewAfterEditText(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectNodesPreOrder(root, nodes, cloneSelf = false)
        var seenEditText = false
        for (node in nodes) {
            val className = node.className?.toString() ?: ""
            if (!seenEditText && className == "android.widget.EditText") {
                seenEditText = true
                Log.d(TAG, "已定位 POI 搜索输入框: text=${node.text}, hint=${node.hintText}")
            } else if (seenEditText && className.contains("RecyclerView")) {
                recycleNodesExcept(nodes, node)
                return node
            }
        }
        recycleNodesExcept(nodes, null)
        return null
    }

    private fun collectNodesPreOrder(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, cloneSelf: Boolean = true) {
        if (cloneSelf) out.add(AccessibilityNodeInfo.obtain(node))
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            out.add(child)
            collectNodesPreOrder(child, out, cloneSelf = false)
        }
    }

    private fun recycleNodesExcept(nodes: List<AccessibilityNodeInfo>, keep: AccessibilityNodeInfo?) {
        for (node in nodes) {
            if (node !== keep) node.recycle()
        }
    }

    /**
     * 兜底策略：查找底部“首页”按钮，提取其 Y 坐标，盲点屏幕水平正中 (X = screenW / 2)。
     */
    private fun findAndClickShootButtonFallback(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        val homeNodes = service.findNodesByText("首页", MatchMode.EXACT)
        try {
            val homeNode = homeNodes.firstOrNull {
                val rect = android.graphics.Rect()
                it.getBoundsInScreen(rect)
                it.isVisibleToUser && rect.centerY() > screenH * 0.8
            }
            if (homeNode == null) {
                Log.w(TAG, "兜底: 未在底部找到 '首页' 节点，无法推算拍摄入口坐标")
                return false
            }

            val rect = android.graphics.Rect()
            homeNode.getBoundsInScreen(rect)
            val centerY = rect.centerY()
            val centerX = screenW / 2
            Log.i(TAG, "兜底: 根据底部 '首页' Y坐标($centerY)，向屏幕中心($centerX, $centerY)发送 Tap")
            return service.performTap(centerX, centerY)
        } finally {
            ClawAccessibilityService.recycleNodes(homeNodes)
        }
    }
}
