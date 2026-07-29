package com.apk.claw.android.apps.douyin.tools

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.utils.DouyinUiUtils
import com.apk.claw.android.apps.douyin.utils.MicSeatPixelAnalyzer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.core.MlKitOcrUtils
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 抖音开启直播工具。
 *
 * 参数：
 * 1. live_type: 直播类型。支持 "video" (视频直播，默认) 和 "audio" (语音直播)。
 * 2. visibility: 可见范围。支持 "public" (所有人可见) 和 "test" (试播彩排)。
 * 3. is_chatroom: 仅视频直播有效，是否开启聊天室模式（9宫格布局），默认为 true。
 */
class StartLiveTool : BaseTool() {

    companion object {
        private const val TAG = "StartLive"
        private const val WAIT_MS = 2000L
        private const val LONG_WAIT_MS = 4000L
        private const val SCREENSHOT_WIDTH = 720
        private const val SCREENSHOT_QUALITY = 80
    }

    override fun getName() = "dy_start_live"
    override fun getDisplayName() = "抖音-开启直播"

    override fun getDescriptionEN() = "Start a live broadcast on Douyin. Supports video live (with optional chatroom) and audio live (语音聊 mode)."
    override fun getDescriptionCN() = "在抖音上开启直播，支持视频直播（可配置聊天室）和语音直播（语音聊模式）。"

    override fun getParameters() = listOf(
        ToolParameter("live_type", "string", "直播类型：video (视频直播，默认), audio (语音直播)", false),
        ToolParameter("visibility", "string", "可见范围：public (所有人可见，默认), test (试播彩排)", false),
        ToolParameter("is_chatroom", "boolean", "仅视频直播有效：是否开启聊天室模式（9宫格布局），默认为 true", false),
        ToolParameter("require_mic_approval", "boolean", "是否在开播后设置连线申请权限为'需要申请'模式，默认为 false", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val liveType = params["live_type"]?.toString()?.lowercase() ?: "video"
        val isAudio = liveType == "audio"
        val visibility = params["visibility"]?.toString()?.lowercase() ?: "public"
        val isChatroom = when (val v = params["is_chatroom"]) {
            is Boolean -> v
            is String -> v.lowercase() == "true"
            else -> true
        }

        val requireMicApproval = when (val v = params["require_mic_approval"]) {
            is Boolean -> v
            is String -> v.lowercase() == "true"
            else -> false
        }

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "开始开启直播: liveType=$liveType visibility=$visibility isChatroom=$isChatroom requireMicApproval=$requireMicApproval")

        val currentPage = DouyinPageDetector.detect(service)
        if (currentPage == "anchor_live_room") {
            Log.i(TAG, "检测到已在主播直播间，跳过开播流程")
            var micOk = false
            if (requireMicApproval) {
                micOk = setupMicApprovalPermission(service, screenW, screenH)
                if (!micOk) {
                    return ToolResult.error(
                        "连线申请权限设置失败。当前仍在主播直播间，可再次调用本工具（仅设置 require_mic_approval=true），无需重新开播。"
                    )
                }
            }
            val result = fetchShareLink()
            val shareLink = (result.data as? Map<*, *>)?.get("share_link")?.toString()
            val resultData = mutableMapOf<String, Any>(
                "message" to if (requireMicApproval && micOk)
                    "直播已在运行中，连线申请权限已设置为'需要申请'"
                else
                    "直播已在运行中"
            )
            if (shareLink != null) resultData["share_link"] = shareLink
            if (micOk) resultData["mic_approval"] = "已设置为'需要申请'模式"
            return ToolResult.success(resultData)
        }

        // 1. 导航到首页
        Log.i(TAG, "[Step 1] 导航到首页")
        val navTool = NavigateToTool()
        navTool.execute(mapOf("target" to "feed"))
        Thread.sleep(WAIT_MS)

        // 2. 点击 "+"
        Log.i(TAG, "[Step 2] 点击 '+' 按钮")
        if (!clickById(service, DouyinResIds.PUBLISH_PLUS_BTN_ID, screenW, screenH)) {
            Log.w(TAG, "未找到发布按钮 ID，尝试通过文字或相对坐标点击")
            if (!clickByTextPartially(service, "发布", screenW, screenH)) {
                service.performTap(screenW / 2, (screenH * 0.95).toInt())
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        // 3. 点击 "开直播"
        Log.i(TAG, "[Step 3] 点击 '开直播' 按钮")
        if (!clickByTextPartially(service, "开直播", screenW, screenH)) {
            Log.w(TAG, "未找到 '开直播' 按钮，尝试通过 ID 或相对坐标点击")
            if (!clickById(service, DouyinResIds.LIVE_START_TAB_BTN_ID, screenW, screenH)) {
                service.performTap((screenW * 0.5).toInt(), (screenH * 0.93).toInt())
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        return if (isAudio) {
            executeAudioLive(service, visibility, requireMicApproval, screenW, screenH)
        } else {
            executeVideoLive(service, visibility, isChatroom, requireMicApproval, screenW, screenH)
        }
    }

    private fun executeVideoLive(
        service: ClawAccessibilityService,
        visibility: String,
        isChatroom: Boolean,
        requireMicApproval: Boolean,
        screenW: Int,
        screenH: Int
    ): ToolResult {
        // 3.5 切换到 "视频" 标签 (新版本默认可能是语音)
        Log.i(TAG, "[Step 3.5] 切换到 '视频' 标签")
        if (!clickByTextPartially(service, "视频", screenW, screenH)) {
            Log.w(TAG, "未找到 '视频' 标签，尝试通过 ID 或相对坐标点击")
            if (!clickById(service, DouyinResIds.LIVE_TYPE_TAB_BTN_ID, screenW, screenH)) {
                service.performTap((screenW * 0.3).toInt(), (screenH * 0.1).toInt())
            }
        }
        Thread.sleep(WAIT_MS)

        // 4. 设置可见范围
        setVisibility(service, visibility, screenW, screenH)

        // 5. 设置聊天室
        Log.i(TAG, "[Step 5] 设置聊天室模式: $isChatroom")

        Log.i(TAG, "点击 '聊天室' 入口")
        if (!clickByTextPartially(service, "聊天室", screenW, screenH)) {
            Log.w(TAG, "未找到 '聊天室' 入口，尝试通过 ID 或相对坐标点击")
            if (!clickById(service, DouyinResIds.LIVE_TOOL_TITLE_ID, screenW, screenH)) {
                service.performTap((screenW * 0.4).toInt(), (screenH * 0.77).toInt())
            }
        }
        Thread.sleep(WAIT_MS)

        // 旧版抖音：聊天室子面板有开关/模式/布局选择
        val switchNodes = service.findNodesById(DouyinResIds.LIVE_CHATROOM_SWITCH_ID)
        val switchNode = PageUtils.pickVisibleNode(switchNodes, screenW, screenH)
        val hasOldChatroomPanel = switchNode != null
        if (hasOldChatroomPanel) {
            if (isChatroom && !switchNode.isChecked) {
                Log.i(TAG, "开启聊天室开关")
                switchNode.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                Thread.sleep(WAIT_MS)
            } else if (!isChatroom && switchNode.isChecked) {
                Log.i(TAG, "关闭聊天室开关")
                switchNode.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                Thread.sleep(WAIT_MS)
            } else {
                Log.i(TAG, "聊天室开关状态已符合预期: ${switchNode.isChecked}")
            }
        }
        ClawAccessibilityService.recycleNodes(switchNodes)

        if (hasOldChatroomPanel && isChatroom) {
            Log.i(TAG, "选择连线模式：聊天室")
            if (!clickById(service, DouyinResIds.LIVE_CHATROOM_MODE_BTN_ID, screenW, screenH)) {
                clickByTextPartially(service, "聊天室", screenW, screenH)
            }
            Thread.sleep(WAIT_MS)

            Log.i(TAG, "选择布局：9宫格")
            if (!clickByTextPartially(service, "9宫格", screenW, screenH)) {
                clickById(service, DouyinResIds.LIVE_CHATROOM_LAYOUT_9_BTN_ID, screenW, screenH)
            }
            Thread.sleep(WAIT_MS)
        }

        if (hasOldChatroomPanel) {
            Log.i(TAG, "返回主设置页")
            service.pressBack()
            Thread.sleep(WAIT_MS)
        } else {
            Log.i(TAG, "新版抖音：聊天室入口已点击，无需子面板操作")
        }

        // 6. 阅读并同意协议 (如果未勾选)
        checkAndAcceptAgreement(service, screenW, screenH)

        // 7. 开启直播
        Log.i(TAG, "[Step 7] 点击 '开启聊天室直播' / '开始视频直播'")
        if (!clickByTextPartially(service, "开启聊天室直播", screenW, screenH) &&
            !clickByTextPartially(service, "开始视频直播", screenW, screenH)) {
            Log.w(TAG, "未找到开始直播按钮文本，尝试通过 ID 或相对坐标点击")
            if (!clickById(service, DouyinResIds.LIVE_START_FINAL_BTN_ID, screenW, screenH)) {
                service.performTap(screenW / 2, (screenH * 0.83).toInt())
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        if (isChatroom) {
            Thread.sleep(2000)
            captureEmptySeatTemplate(service, screenW, screenH)
        }

        var micOk = false
        if (requireMicApproval) {
            micOk = setupMicApprovalPermission(service, screenW, screenH)
            if (!micOk) {
                return ToolResult.error(
                    "直播已开启，但连线申请权限设置失败。当前仍在主播直播间，可再次调用本工具（仅设置 require_mic_approval=true），无需重新开播。"
                )
            }
        }

        val result = fetchShareLink()

        if (requireMicApproval && micOk) {
            val rd = mutableMapOf<String, Any>(
                "mic_approval" to "已设置为'需要申请'模式"
            )
            val prev = result.data as? Map<*, *>
            if (prev != null) {
                for ((k, v) in prev) if (k is String && v != null) rd[k] = v
            }
            rd["message"] = "成功开启直播并设置连线申请权限为'需要申请'模式"
            result.data = rd
        }

        return result
    }
 
    private fun executeAudioLive(
        service: ClawAccessibilityService,
        visibility: String,
        requireMicApproval: Boolean,
        screenW: Int,
        screenH: Int
    ): ToolResult {
        // 3.5 切换到 "语音" 标签
        Log.i(TAG, "[Step 3.5] 切换到 '语音' 标签")
        if (!clickByTextPartially(service, "语音", screenW, screenH)) {
            Log.w(TAG, "未找到 '语音' 标签，尝试通过 ID 或相对坐标点击")
            clickById(service, DouyinResIds.LIVE_TYPE_TAB_BTN_ID, screenW, screenH)
        }
        Thread.sleep(WAIT_MS)

        // 4. 点击 "语音聊" 子类型
        Log.i(TAG, "[Step 4] 点击 '语音聊' 子类型")
        if (!clickByTextPartially(service, "语音聊", screenW, screenH)) {
            Log.w(TAG, "未找到 '语音聊' 选项，跳过（可能已默认选中）")
        }
        Thread.sleep(WAIT_MS)

        // 5. 设置可见范围
        setVisibility(service, visibility, screenW, screenH)

        // 6. 阅读并同意协议 (如果未勾选)
        checkAndAcceptAgreement(service, screenW, screenH)

        // 7. 开启语音直播
        Log.i(TAG, "[Step 7] 点击 '开启聊天室' 开始语音直播")
        if (!clickByTextPartially(service, "开启聊天室", screenW, screenH)) {
            Log.w(TAG, "未找到 '开启聊天室' 按钮文本，尝试通过 ID 或相对坐标点击")
            if (!clickById(service, DouyinResIds.LIVE_START_FINAL_BTN_ID, screenW, screenH)) {
                service.performTap(screenW / 2, (screenH * 0.83).toInt())
            }
        }
        Thread.sleep(LONG_WAIT_MS)

        Thread.sleep(2000)
        captureEmptySeatTemplate(service, screenW, screenH)

        var micOk = false
        if (requireMicApproval) {
            micOk = setupMicApprovalPermission(service, screenW, screenH)
            if (!micOk) {
                return ToolResult.error(
                    "直播已开启，但连线申请权限设置失败。当前仍在主播直播间，可再次调用本工具（仅设置 require_mic_approval=true），无需重新开播。"
                )
            }
        }

        val result = fetchShareLink()

        if (requireMicApproval && micOk) {
            val rd = mutableMapOf<String, Any>(
                "mic_approval" to "已设置为'需要申请'模式"
            )
            val prev = result.data as? Map<*, *>
            if (prev != null) {
                for ((k, v) in prev) if (k is String && v != null) rd[k] = v
            }
            rd["message"] = "成功开启直播并设置连线申请权限为'需要申请'模式"
            result.data = rd
        }

        return result
    }

    private fun setVisibility(service: ClawAccessibilityService, visibility: String, screenW: Int, screenH: Int) {
        Log.i(TAG, "[Step] 设置可见范围: $visibility")
        if (!clickById(service, DouyinResIds.LIVE_START_VISIBILITY_ENTRY_ID, screenW, screenH)) {
            Log.w(TAG, "未找到可见范围入口，尝试文字点击")
            clickByTextPartially(service, "可见", screenW, screenH)
        }
        Thread.sleep(WAIT_MS)

        if (visibility == "test") {
            Log.i(TAG, "选择 '试播彩排'")
            if (!clickByTextPartially(service, "试播", screenW, screenH)) {
                clickById(service, DouyinResIds.LIVE_VISIBILITY_TEST_BTN_ID, screenW, screenH)
            }
            Thread.sleep(WAIT_MS)
            Log.i(TAG, "点击试播页 '完成'")
            if (!clickByTextPartially(service, "完成", screenW, screenH)) {
                clickById(service, DouyinResIds.LIVE_VISIBILITY_DONE_BTN_ID, screenW, screenH)
            }
        } else {
            Log.i(TAG, "选择 '所有人可见'")
            if (!clickByTextPartially(service, "所有人可见", screenW, screenH)) {
                clickById(service, DouyinResIds.LIVE_VISIBILITY_PUBLIC_BTN_ID, screenW, screenH)
            }
        }
        Thread.sleep(LONG_WAIT_MS)
    }

    private fun checkAndAcceptAgreement(service: ClawAccessibilityService, screenW: Int, screenH: Int) {
        Log.i(TAG, "[Step] 检查协议勾选")
        val checkboxNodes = service.findNodesById(DouyinResIds.LIVE_AGREEMENT_CHECKBOX_ID)
        val checkbox = PageUtils.pickVisibleNode(checkboxNodes, screenW, screenH)
        if (checkbox != null && !checkbox.isSelected) {
            Log.i(TAG, "勾选协议")
            val b = Rect()
            checkbox.getBoundsInScreen(b)
            service.performTap(b.centerX(), b.centerY())
            Thread.sleep(WAIT_MS)
        }
        ClawAccessibilityService.recycleNodes(checkboxNodes)
    }

    private fun captureEmptySeatTemplate(service: ClawAccessibilityService, screenW: Int, screenH: Int) {
        try {
            val bitmap = service.takeScreenshot(3000, 0)
            if (bitmap == null) {
                Log.w(TAG, "空麦位模板采集：截图失败，跳过")
                return
            }
            try {
                val slots = DouyinUiUtils.getVoiceLiveMicSlotsForPixelAnalysis(service, screenW, screenH)
                if (slots.size < 2) {
                    Log.w(TAG, "空麦位模板采集：格子数不足 (${slots.size})，跳过")
                    return
                }
                val count = MicSeatPixelAnalyzer.captureAllTemplates(bitmap, slots)
                Log.i(TAG, "空麦位模板采集: ${if (count > 0) "成功(${count}个位置)" else "失败"}")
            } finally {
                bitmap.recycle()
            }
        } catch (e: Exception) {
            Log.e(TAG, "空麦位模板采集异常，不影响开播流程", e)
        }
    }

    private fun fetchShareLink(): ToolResult {
        Log.i(TAG, "[Step] 获取直播间分享链接")
        val shareLinkTool = GetLiveShareLinkTool()
        val shareResult = shareLinkTool.execute(emptyMap())

        val resultData = mutableMapOf<String, Any>(
            "message" to "成功开启直播"
        )

        if (shareResult.isSuccess) {
            val data = shareResult.data as? Map<*, *>
            val link = data?.get("share_link")?.toString()
            if (link != null) {
                resultData["share_link"] = link
                resultData["message"] = "成功开启直播并获取分享链接"
            }
        } else {
            Log.w(TAG, "开启直播成功，但获取分享链接失败: ${shareResult.error}")
            resultData["message"] = "成功开启直播，但获取分享链接失败: ${shareResult.error}"
        }

        return ToolResult.success(resultData)
    }

    private fun clickById(service: ClawAccessibilityService, id: String, screenW: Int, screenH: Int): Boolean {
        val nodes = service.findNodesById(id)
        return try {
            val node = PageUtils.pickVisibleNode(nodes, screenW, screenH)
            if (node != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                val ok = service.performTap(b.centerX(), b.centerY())
                Log.d(TAG, "clickById: id=$id ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 设置连线申请权限为"需要申请"。
     *
     * 设置页内容由 Lynx 引擎渲染，无障碍树不可见。
     * 策略：ML Kit 端上 OCR 精确定位 + 坐标转换 + readTitleText 验证。
     */
    private fun setupMicApprovalPermission(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ): Boolean {
        try {
            debugLog("[MicApproval] === 开始 === screenW=$screenW screenH=$screenH")

            Thread.sleep(2000)
            val page = DouyinPageDetector.detect(service)
            debugLog("[MicApproval] 当前页面: $page")

            // Step 1: 复用 DouyinUiUtils.openConnectPanel 打开连线管理面板
            debugLog("[MicApproval] Step1: 打开连线管理面板")
            val panelOpened = DouyinUiUtils.openConnectPanel(service, screenW, screenH)
            if (!panelOpened) {
                debugLog("[MicApproval] FAIL: Step1 openConnectPanel 返回 false")
                val stateAfterFail = DouyinPageDetector.detect(service)
                if (stateAfterFail == "anchor_live_room") {
                    debugLog("[MicApproval] 当前仍在主播直播间，不按 Back，直接返回失败")
                    return false
                }
                safeReturnToLiveRoom(service, screenW, screenH)
                return false
            }
            debugLog("[MicApproval] Step1: 连线管理面板已打开")

            // Step 2: 点击设置按钮，增加状态验证和坐标兜底
            debugLog("[MicApproval] Step2: 点击设置按钮(oxw)")
            // 防御性验证：确保仍在连线管理面板
            val pageBeforeStep2 = DouyinPageDetector.detect(service)
            debugLog("[MicApproval] Step2: 点击前页面状态=$pageBeforeStep2")
            if (pageBeforeStep2 != "anchor_connect_management") {
                debugLog("[MicApproval] FAIL: Step2 页面状态异常，不是 anchor_connect_management")
                safeReturnToLiveRoom(service, screenW, screenH)
                return false
            }

            var clickedSettings = clickById(service, DouyinResIds.CONNECT_PANEL_SETTINGS_BTN_ID, screenW, screenH)
            if (!clickedSettings) {
                // 坐标兜底：bounds=[933,1008][1023,1098] 在 1080px 宽屏上
                val fallbackTapX = (screenW * 0.91).toInt()
                val fallbackTapY = (screenH * 0.44).toInt()
                debugLog("[MicApproval] Step2: findNodesById(oxw) 失败，兜底坐标点击 ($fallbackTapX, $fallbackTapY)")
                service.performTap(fallbackTapX, fallbackTapY)
                Thread.sleep(1500)
                // 重试一次 ID 点击
                clickedSettings = clickById(service, DouyinResIds.CONNECT_PANEL_SETTINGS_BTN_ID, screenW, screenH)
            }
            Thread.sleep(2700)

            // 验证是否进入了设置页（标题可能是"聊天室设置"或"连线设置"）
            val settingsTitle = readTitleText(service, screenW, screenH)
            debugLog("[MicApproval] Step2.5: 页面标题='$settingsTitle'")
            if (settingsTitle != "聊天室设置" && settingsTitle != "连线设置") {
                // 再次检查页面状态
                val pageAfterStep2 = DouyinPageDetector.detect(service)
                debugLog("[MicApproval] Step2.5: 标题不匹配，当前页面=$pageAfterStep2")
                if (pageAfterStep2 == "anchor_connect_management") {
                    // 还在连线管理面板，设置按钮没响应，重试一次坐标点击
                    debugLog("[MicApproval] Step2.5: 仍在连线管理面板，重试坐标点击")
                    val retryTapX = (screenW * 0.91).toInt()
                    val retryTapY = (screenH * 0.44).toInt()
                    service.performTap(retryTapX, retryTapY)
                    Thread.sleep(2700)
                    val retryTitle = readTitleText(service, screenW, screenH)
                    debugLog("[MicApproval] Step2.5: 重试后标题='$retryTitle'")
                    if (retryTitle != "聊天室设置" && retryTitle != "连线设置") {
                        debugLog("[MicApproval] FAIL: 重试后仍未进入设置页")
                        safeReturnToLiveRoom(service, screenW, screenH)
                        return false
                    }
                } else {
                    debugLog("[MicApproval] FAIL: 未进入设置页，页面=$pageAfterStep2")
                    safeReturnToLiveRoom(service, screenW, screenH)
                    return false
                }
            }

            val scrollTopRatio = 0.47f
            val scrollBottomRatio = 0.96f
            val scrollTop = (screenH * scrollTopRatio).toInt()
            val scrollBottom = (screenH * scrollBottomRatio).toInt()
            val midX = screenW / 2
            val tapX = (screenW * 0.75).toInt()  // 点击右侧（">不需要申请"区域）
            val swipeMargin = (screenH * 0.04f).toInt()
            debugLog("[MicApproval] scrollRange=[$scrollTop, $scrollBottom] midX=$midX tapX=$tapX")

            // Step 3: 滚动 + ML Kit OCR 精确定位 + 点击 + readTitleText 验证
            var enteredPermission = false

            for (round in 0..5) {
                if (round > 0) {
                    debugLog("[MicApproval] 第${round}次向上滑动")
                    service.performSwipe(
                        midX, scrollBottom - swipeMargin,
                        midX, scrollTop + swipeMargin,
                        350
                    )
                    Thread.sleep(1200)
                }

                val bitmap = service.takeScreenshot(2000L, 0)
                if (bitmap == null) {
                    debugLog("[MicApproval] round=$round 截图失败，继续")
                    continue
                }
                val bitmapH = bitmap.height

                val ocrRect = try {
                    val startMs = System.currentTimeMillis()
                    val rect = MlKitOcrUtils.findTextByKeywords(bitmap, listOf("连线", "权限"))
                    val elapsed = System.currentTimeMillis() - startMs
                    debugLog("[MicApproval] round=$round OCR耗时=${elapsed}ms rect=$rect bitmapH=$bitmapH")

                    if (rect == null) {
                        val allHits = MlKitOcrUtils.recognizeText(bitmap)
                        debugLog("[MicApproval] round=$round OCR全量结果(${allHits.size}条):")
                        allHits.forEach { debugLog("  '${it.text}' box=${it.boundingBox}") }
                    }
                    rect
                } finally {
                    bitmap.recycle()
                }

                if (ocrRect == null) {
                    debugLog("[MicApproval] round=$round OCR未检测到'连线+权限'关键词，继续滑动")
                    continue
                }

                val tapY = (ocrRect.centerY().toLong() * screenH / bitmapH).toInt()
                    .coerceIn(scrollTop, scrollBottom)
                debugLog("[MicApproval] OCR精确定位: bitmapY=${ocrRect.centerY()} -> screenY=$tapY, tapX=$tapX")

                service.performTap(tapX, tapY)
                Thread.sleep(800)

                var title = readTitleText(service, screenW, screenH)
                if (title.isEmpty()) {
                    Thread.sleep(400)
                    title = readTitleText(service, screenW, screenH)
                }
                debugLog("[MicApproval] 点击后页面标题='$title'")

                if (title == "连线申请权限") {
                    enteredPermission = true
                    debugLog("[MicApproval] 成功进入权限详情页! tapY=$tapY")
                    break
                }

                if (title != "聊天室设置" && title.isNotEmpty()) {
                    debugLog("[MicApproval] 误入其他页面(title='$title')，按返回")
                    service.pressBack()
                    Thread.sleep(800)
                }
            }

            if (!enteredPermission) {
                debugLog("[MicApproval] FAIL: 6轮都未进入连线申请权限页面")
                safeReturnToLiveRoom(service, screenW, screenH)
                return false
            }

            // Step 4: 在权限详情页检查当前状态并点击"需要申请"
            Thread.sleep(500)
            val step4Bitmap = service.takeScreenshot(2000L, 0)
            if (step4Bitmap != null) {
                val step4BitmapW = step4Bitmap.width
                val step4BitmapH = step4Bitmap.height
                val allStep4Hits = try {
                    MlKitOcrUtils.recognizeText(step4Bitmap)
                } finally {
                    step4Bitmap.recycle()
                }
                debugLog("[MicApproval] Step4 OCR结果(${allStep4Hits.size}条):")
                allStep4Hits.forEach { debugLog("  '${it.text}' box=${it.boundingBox}") }

                // 检查当前是否已是"需要申请"状态（标题右侧显示"需要申请 >"）
                // 连线设置页的 Step3 入口文字 "需要申请 >" 和详情页内的选项 "需要申请" 不同
                // 详情页内有：不需要申请、需要申请、仅接收粉丝的连线申请、仅允许通过邀请连线
                // 需要精确匹配"需要申请"，排除"不需要申请"
                val needApplyHit = allStep4Hits.find { hit ->
                    val t = hit.text.trim()
                    (t == "需要申请" || t == "需要中请" || t == "需要申清") && hit.boundingBox != null
                }
                val notNeedHit = allStep4Hits.find { hit ->
                    hit.text.contains("不需要") && hit.boundingBox != null
                }

                // 判断当前选中状态：如果"需要申请"行有选中标记（通常在 y 坐标更高处），
                // 或者入口处已显示"需要申请"，则跳过
                // 简化逻辑：如果 needApplyHit 在 notNeedHit 下方，说明列表顺序是
                // "不需要申请"（上）→"需要申请"（下），这是详情页
                if (needApplyHit != null) {
                    val tapX4 = (needApplyHit.boundingBox!!.centerX().toLong() * screenW / step4BitmapW).toInt()
                    val tapY4 = (needApplyHit.boundingBox!!.centerY().toLong() * screenH / step4BitmapH).toInt()
                    debugLog("[MicApproval] Step4: 精确定位'${needApplyHit.text}' -> tap($tapX4, $tapY4)")
                    service.performTap(tapX4, tapY4)
                    Thread.sleep(1000)

                    val verifyBitmap = service.takeScreenshot(2000L, 0)
                    if (verifyBitmap != null) {
                        try {
                            val allHits = MlKitOcrUtils.recognizeText(verifyBitmap)
                            debugLog("[MicApproval] Step4验证: OCR结果(${allHits.size}条):")
                            allHits.forEach { debugLog("  '${it.text}' box=${it.boundingBox}") }
                        } finally {
                            verifyBitmap.recycle()
                        }
                    }
                } else {
                    debugLog("[MicApproval] Step4: OCR未定位'需要申请'，兜底区域扫描")
                    val startY = (screenH * 0.55).toInt()
                    val endY = (screenH * 0.85).toInt()
                    val step = (endY - startY) / 5
                    for (i in 0..5) {
                        service.performTap(midX, startY + step * i)
                        Thread.sleep(500)
                    }
                }
            } else {
                debugLog("[MicApproval] Step4: 截图失败")
            }
            debugLog("[MicApproval] Step4 完成")

            safeReturnToLiveRoom(service, screenW, screenH)
            debugLog("[MicApproval] === 完成 ===")
            return true
        } catch (e: Exception) {
            debugLog("[MicApproval] 异常: ${e.message}")
            Log.e(TAG, "[MicApproval] 设置过程异常", e)
            try { safeReturnToLiveRoom(service, screenW, screenH) } catch (_: Exception) {}
            return false
        }
    }

    private fun readTitleText(service: ClawAccessibilityService, screenW: Int, screenH: Int): String {
        val nodes = service.findNodesById(DouyinResIds.CHATROOM_SETTINGS_TITLE_ID)
        return try {
            val node = PageUtils.pickVisibleNode(nodes, screenW, screenH)
            node?.text?.toString() ?: ""
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    private fun safeReturnToLiveRoom(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ) {
        for (i in 0..5) {
            val page = DouyinPageDetector.detect(service)
            when (page) {
                "anchor_live_room" -> {
                    Log.d(TAG, "[MicApproval] 已回到主播直播间")
                    return
                }
                "live_close_confirm" -> {
                    Log.d(TAG, "[MicApproval] 检测到关播确认弹窗，点击取消 (${i + 1}/6)")
                    val clicked = clickByTextPartially(service, "取消", screenW, screenH)
                    if (clicked) {
                        Log.d(TAG, "[MicApproval] 已通过文字匹配点击取消按钮")
                    } else {
                        Log.w(TAG, "[MicApproval] 文字匹配'取消'失败")
                    }
                    Thread.sleep(800)
                    // 验证弹窗是否关闭
                    val afterPage = DouyinPageDetector.detect(service)
                    if (afterPage == "live_close_confirm") {
                        Log.w(TAG, "[MicApproval] 取消按钮点击后弹窗未关闭，重试文字点击")
                        clickByTextPartially(service, "取消", screenW, screenH)
                        Thread.sleep(800)
                    }
                }
                else -> {
                    Log.d(TAG, "[MicApproval] 当前页面: $page, 执行 pressBack (${i + 1}/6)")
                    service.pressBack()
                    Thread.sleep(800)
                }
            }
        }
        Log.w(TAG, "[MicApproval] 多次返回后仍未回到主播直播间")
    }

    private fun clickByTextPartially(service: ClawAccessibilityService, part: String, screenW: Int, screenH: Int): Boolean {
        val nodes = service.findNodesByText(part)
        return try {
            // 优先找完全匹配的节点，避免误点击（例如"聊天室"误点成"开启聊天室直播"）
            val exactNode = nodes.find { it.text?.toString() == part }
            val node = exactNode ?: PageUtils.pickVisibleNode(nodes, screenW, screenH)

            if (node != null) {
                val b = Rect()
                node.getBoundsInScreen(b)
                val ok = service.performTap(b.centerX(), b.centerY())
                Log.d(TAG, "clickByTextPartially: part=$part ok=$ok bounds=$b")
                ok
            } else false
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    private val debugLogFile: File by lazy {
        val dir = File("/sdcard/Download/swarmclaw_debug")
        dir.mkdirs()
        File(dir, "mic_approval.log")
    }

    private fun debugLog(msg: String) {
        Log.d(TAG, msg)
        try {
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            debugLogFile.appendText("[$ts] $msg\n")
        } catch (_: Exception) {}
    }

    private fun saveDebugScreenshot(bitmap: Bitmap, label: String) {
        try {
            val dir = File("/sdcard/Download/swarmclaw_debug")
            dir.mkdirs()
            val ts = SimpleDateFormat("HHmmss", Locale.US).format(Date())
            val file = File(dir, "${label}_${ts}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            debugLog("[DEBUG] 截图已保存: ${file.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "[DEBUG] 保存截图失败: ${e.message}")
        }
    }
}
