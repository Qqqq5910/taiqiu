package com.apk.claw.android.apps.douyin.tools

import android.util.Log
import com.apk.claw.android.apps.douyin.popupBlockedError
import com.apk.claw.android.apps.douyin.utils.DouyinWaitUtils
import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.floating.publish.PublishMediaMetadataResolver
import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.FloatingOverlayTool
import com.apk.claw.android.utils.UiWaitUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * 发布结果验证工具。
 * 1. 弹出验证准备悬浮窗 (verification_ready)，等待用户启动检测。
 * 2. 进入「我」主页，通过主页搜索查找并进入已发布作品。
 * 3. 如果 get_share_link=true，继续获取当前作品分享链接；只有链接获取成功后才展示成功面板。
 * 4. 如果无需分享链接，作品匹配成功即展示成功面板；失败时提供重试或展示最终失败面板。
 */
class VerifyPublishResultTool : BaseTool() {

    companion object {
        private const val TAG = "VerifyRecentPublish"
        private const val SEARCH_RESULT_DESC_ID = "com.ss.android.ugc.aweme:id/desc"
        private const val MAX_PUBLISHED_TITLE_LENGTH = 30
    }

    override fun getName() = "dy_verify_publish_result"

    override fun getDisplayName() = "验证发布结果"

    override fun getDescriptionEN() =
        "Orchestration tool for verifying the recently published Douyin video. It displays the verification floating overlay, waits for user confirmation, then searches from the user's profile using description and matches title + description + optional hashtags in published-video search results. If get_share_link is true, the tool only succeeds after obtaining the matched video's share link. Required parameters: description, keep_alive_days_text or keep_alive_days. Optional parameters: title, hashtags, get_share_link (boolean, default false)."

    override fun getDescriptionCN() =
        "发布结果验证工具。该工具会弹出检测悬浮窗，等待用户启动检测后，进入抖音个人主页，通过作品描述正文搜索，并用标题、描述正文和可选 Hashtag 拼接后的文本匹配已发布作品。当 get_share_link=true 时，必须继续获取匹配作品分享链接后才算验证成功。必填参数：description、keep_alive_days_text 或 keep_alive_days；可选参数：title、hashtags、get_share_link。"

    override fun getParameters() = listOf(
        ToolParameter("title", "string", "作品标题，可选；会与 description 和 hashtags 拼接后作为验证文本", false),
        ToolParameter("description", "string", "作品描述正文，不包含 Hashtag", true),
        ToolParameter("hashtags", "string", "Hashtag 标签文本，可选，如 '#美食 #探店'", false),
        ToolParameter("keep_alive_days_text", "string", "作品需保持在线天数文案，如 '3 天' 或 '3'", false),
        ToolParameter("keep_alive_days", "number", "作品需保持在线天数，例如 10", false),
        ToolParameter("url", "string", "视频或图片素材原始 URL，用于结果态任务卡片展示", false),
        ToolParameter("video_cover_url", "string", "封面", false),
        ToolParameter("duration_text", "string", "时长文案，优先于 video_duration", false),
        ToolParameter("size_text", "string", "大小文案，优先于 video_size", false),
        ToolParameter("video_duration", "number", "视频真实时长，单位秒；大于等于 10000 时按毫秒兼容", false),
        ToolParameter("video_size", "number", "视频真实大小，单位字节", false),
        ToolParameter("video_duration_seconds", "number", "视频真实时长，单位秒", false),
        ToolParameter("video_size_bytes", "number", "视频真实大小，单位字节", false),
        ToolParameter("poi_name", "string", "POI名称", false),
        ToolParameter("task_id", "string", "发布任务 ID，用于恢复同一任务流的任务卡片素材信息", false),
        ToolParameter("metadata_json", "string", "发布任务 UI 透传元数据，可包含 task_id", false),
        ToolParameter("get_share_link", "boolean", "验证成功后是否必须继续获取作品分享链接，默认 false", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val title = optionalString(params, "title", "").trim()
        val rawDescription = requireString(params, "description").trim()
        val hashtags = optionalString(params, "hashtags", "").trim()
        val keepAliveDaysText = resolveKeepAliveDaysText(params)
        val getShareLink = optionalBoolean(params, "get_share_link", false)
        val verificationTitle = title.take(MAX_PUBLISHED_TITLE_LENGTH)
        val expectedPublishedText = joinNonBlank(verificationTitle, rawDescription, hashtags)

        val overlayTool = FloatingOverlayTool()

        // UI Base Params
        val uiParams = mutableMapOf<String, Any>(
            "template" to "publish_task",
            "description" to rawDescription,
            "keep_alive_days_text" to keepAliveDaysText
        )
        title.takeIf { it.isNotEmpty() }?.let { uiParams["title"] = it }
        hashtags.takeIf { it.isNotEmpty() }?.let { uiParams["hashtags"] = it }
        val url = optionalString(params, "url", "").trim()
        if (url.isNotEmpty()) {
            uiParams["video_uri"] = url
        }
        listOf(
            "video_cover_url", "duration_text", "size_text", "video_duration", "video_size",
            "video_duration_seconds", "video_size_bytes", "poi_name", "task_id", "metadata_json"
        ).forEach { key ->
            params[key]?.let { uiParams[key] = it }
        }
        PublishMediaMetadataResolver.fillMissingMetadata(uiParams, remoteUrl = url.takeIf { it.isNotEmpty() })
        val taskKey = PublishTaskUiPayloadStore.resolveTaskKey(
            explicitTaskId = uiParams["task_id"]?.toString(),
            metadataJson = uiParams["metadata_json"]?.toString(),
        )
        PublishTaskUiPayloadStore.merge(taskKey, uiParams)

        fun displayParams(): MutableMap<String, Any> {
            return PublishTaskUiPayloadStore.mergeForDisplay(taskKey, uiParams).toMutableMap()
        }

        var isFirstCheck = true
        var retryCount = 0
        val maxRetries = 2
        while (true) {
            if (isFirstCheck) {
                // 1. 等待启动检测 (VERIFICATION_READY)
                val readyParams = displayParams()
                readyParams["action"] = "request_choice"
                readyParams["stage"] = "verification_ready"
                readyParams["confirm_value"] = "start_verification"
                readyParams["timeout_ms"] = PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS

                val readyResult = overlayTool.execute(readyParams)
                if (!readyResult.isSuccess) {
                    return ToolResult.error("等待启动检测时异常或超时: ${readyResult.error}")
                }
                val readyValue = (readyResult.data as? Map<*, *>)?.get("result")?.toString()
                if (readyValue == "timeout") {
                    val retryableAction = PublishTaskOverlayDecisionFlow.waitForRetryableFailureAction(
                        overlayTool = overlayTool,
                        uiParams = displayParams(),
                    )
                    if (retryableAction != PublishTaskOverlayDecisionFlow.RetryableFailureAction.RESTART_VERIFICATION) {
                        PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, displayParams())
                        return PublishTaskOverlayDecisionFlow.verificationFailedResult(
                            "用户未在 30 分钟内启动检测，且未重启检测"
                        )
                    }
                    isFirstCheck = false
                } else if (readyValue != "start_verification") {
                    return ToolResult.success(mapOf(
                        "status" to "user_aborted",
                        "message" to "用户未启动检测或中止操作，停止重试"
                    ))
                } else {
                    isFirstCheck = false
                }
            }

            // 2. 检测中 (VERIFYING)
            val verifyingParams = displayParams()
            verifyingParams["action"] = "show_panel"
            verifyingParams["stage"] = "verifying"
            verifyingParams["auto_dismiss_ms"] = 2000L
            overlayTool.execute(verifyingParams)
            
            // 给 UI 过渡时间
            runBlocking { delay(1000L) }

            // 3. 通过个人主页搜索验证作品是否已发布
            val checkResult = verifyPublishedVideoViaProfileSearch(rawDescription, expectedPublishedText)

            if (checkResult.isSuccess) {
                val verifyData = resultDataMap(checkResult)
                if (getShareLink) {
                    val shareResult = GetCurrentVideoShareLinkTool().execute(emptyMap())
                    if (!shareResult.isSuccess) {
                        PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, displayParams())

                        return ToolResult.error("作品已匹配，但获取分享链接失败: ${shareResult.error}")
                    }

                    val successParams = displayParams()
                    successParams["action"] = "show_panel"
                    successParams["stage"] = "publish_success"
                    overlayTool.execute(successParams)

                    return ToolResult.success(mapOf(
                        "status" to "publish_done_verified_with_share_link",
                        "message" to "发布结果验证成功，并已获取作品分享链接。",
                        "verify" to verifyData,
                        "share_link_requested" to true,
                        "share_link_result" to resultDataMap(shareResult)
                    ))
                }

                // 4. 检测成功 (PUBLISH_SUCCESS)
                val successParams = displayParams()
                successParams["action"] = "show_panel"
                successParams["stage"] = "publish_success"
                overlayTool.execute(successParams)
                
                return ToolResult.success(mapOf(
                    "status" to "publish_done_and_verified",
                    "message" to "发布结果验证成功！",
                    "verify" to verifyData,
                    "share_link_requested" to false
                ))
            }

            // 5. 检测失败，提供重试或结束
            if (retryCount >= maxRetries) {
                PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, displayParams())
                
                return ToolResult.success(mapOf(
                    "status" to "verification_failed",
                    "message" to "检测重试已达上限($maxRetries 次)，检测持续不通过: ${checkResult.error}"
                ))
            }

            // 提供重试 (VERIFICATION_FAILED_RETRYABLE)
            val retryableAction = PublishTaskOverlayDecisionFlow.waitForRetryableFailureAction(
                overlayTool = overlayTool,
                uiParams = displayParams(),
            )
            if (retryableAction != PublishTaskOverlayDecisionFlow.RetryableFailureAction.RESTART_VERIFICATION) {
                PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, displayParams())
                return ToolResult.success(mapOf(
                    "status" to "verification_failed",
                    "message" to "用户放弃检测或检测持续不通过: ${checkResult.error}"
                ))
            }
            
            // 用户点击了重启检测，循环回去...
            Log.i(TAG, "用户点击了重启检测，正在重新开始...")
            retryCount++
        }
    }

    /**
     * 进入「我」主页后使用作品描述作为搜索词，只在搜索结果的「作品」Tab 中查找候选作品。
     * 搜索命中后，再用标题、描述正文和 Hashtag 组合出的完整预期文案做归一化匹配，避免只搜到相似描述就误判发布成功。
     */
    private fun verifyPublishedVideoViaProfileSearch(searchQuery: String, expectedPublishedText: String): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        if (searchQuery.isEmpty() || expectedPublishedText.isEmpty()) {
            return ToolResult.error("验证文本为空")
        }

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "开始底层验证流程。搜索文本: $searchQuery, 验证文本: $expectedPublishedText")

        // Step 1: 导航到「我」主页。
        val navTool = NavigateToTool()
        val navRes = navTool.execute(mapOf("target" to "my_profile"))
        if (!navRes.isSuccess) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "VerifyPublish/导航个人主页")
            Log.i(TAG, "导航个人主页失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}")
            val retryNavRes = if (healResult.handled) navTool.execute(mapOf("target" to "my_profile")) else navRes
            if (!retryNavRes.isSuccess) {
                return popupBlockedError("导航到个人主页失败: ${retryNavRes.error}")
            }
        }
        UiWaitUtils.humanSleep(1.0, 0.3)

        // Step 2: 点击个人主页 content-desc="搜索" 的入口；失败时直接调用视觉弹窗自愈方法，再重试当前查找。
        Log.i(TAG, "[Step 2] 点击个人主页搜索入口")
        var searchEntryNodes = service.findNodesByContentDescription("搜索", MatchMode.EXACT)
        try {
            var searchEntry = PageUtils.pickVisibleNode(searchEntryNodes, screenW, screenH)
            if (searchEntry == null) {
                ClawAccessibilityService.recycleNodes(searchEntryNodes)
                val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "VerifyPublish/个人主页搜索入口")
                Log.i(TAG, "个人主页搜索入口失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}, steps=${healResult.attemptedSteps}")
                searchEntryNodes = if (healResult.handled) {
                    service.findNodesByContentDescription("搜索", MatchMode.EXACT)
                } else {
                    emptyList()
                }
                searchEntry = PageUtils.pickVisibleNode(searchEntryNodes, screenW, screenH)
            }
            if (searchEntry == null) {
                return popupBlockedError("未找到 content-desc='搜索' 的主页搜索入口")
            }
            service.clickNode(searchEntry)
        } finally {
            ClawAccessibilityService.recycleNodes(searchEntryNodes)
        }

        // Step 3: 等待搜索输入框出现并输入作品描述。
        Log.i(TAG, "[Step 3] 等待搜索输入框并输入作品描述")
        var searchInput = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 8000L, desc = "主页搜索框") {
            service.findEditTextByHint("搜索主页或全网内容", MatchMode.EXACT)
        }
        if (searchInput == null) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "VerifyPublish/主页搜索框")
            Log.i(TAG, "主页搜索框失败后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}, steps=${healResult.attemptedSteps}")
            if (healResult.handled) {
                searchInput = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 5000L, desc = "主页搜索框-弹窗自愈后重试") {
                    service.findEditTextByHint("搜索主页或全网内容", MatchMode.EXACT)
                }
            }
        }
        if (searchInput == null) {
            return popupBlockedError("未进入主页搜索页，未找到 hint='搜索主页或全网内容' 的输入框")
        }

        try {
            if (!service.setNodeText(searchInput, searchQuery)) {
                return popupBlockedError("输入搜索文本失败")
            }
            UiWaitUtils.humanSleep(0.7, 0.2)
        } finally {
            searchInput.recycle()
        }

        // Step 4: 点击「搜索」触发搜索。
        Log.i(TAG, "[Step 4] 点击搜索按钮触发搜索")
        val searchButtonNodes = service.findNodesByText("搜索", MatchMode.EXACT)
        try {
            val searchButton = PageUtils.pickVisibleNode(searchButtonNodes, screenW, screenH)
                ?: return popupBlockedError("输入搜索文本后未找到 '搜索' 按钮")
            service.clickNode(searchButton)
        } finally {
            ClawAccessibilityService.recycleNodes(searchButtonNodes)
        }

        // Step 5: 等待「作品」Tab 出现并点击，筛选自己发布的作品。
        Log.i(TAG, "[Step 5] 等待并点击 '作品' 筛选")
        val worksTab = UiWaitUtils.waitForFirstVisibleNode(timeoutMs = 15000L, desc = "搜索结果-作品Tab") {
            service.findNodesByText("作品", MatchMode.EXACT)
        } ?: return popupBlockedError("搜索后 15 秒内未出现 '作品' Tab")
        try {
            service.clickNode(worksTab)
        } finally {
            worksTab.recycle()
        }

        // Step 6: 等搜索结果出现，通过 id=desc 读取作品描述节点并匹配。
        Log.i(TAG, "[Step 6] 等待搜索结果 desc 节点")
        if (!UiWaitUtils.waitForNode(timeoutMs = 15000L, desc = "搜索结果作品描述") {
                service.findNodesById(SEARCH_RESULT_DESC_ID)
            }) {
            Log.w(TAG, "[Step 6] 未找到搜索结果 desc 节点: id=$SEARCH_RESULT_DESC_ID, expected=$expectedPublishedText")
            return ToolResult.error("验证失败。筛选作品后 15 秒内未出现搜索结果描述节点，可能未搜索到目标作品")
        }

        val descNodes = service.findNodesById(SEARCH_RESULT_DESC_ID)
        try {
            val visibleDescNodes = descNodes.filter { it.isVisibleToUser }
            val normalizedVerifyText = normalizeText(expectedPublishedText)
            val candidates = visibleDescNodes.mapNotNull { node ->
                val text = node.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) null else text
            }
            val matchedNode = visibleDescNodes.firstOrNull { node ->
                matchContent(node.text?.toString().orEmpty(), expectedPublishedText)
            }

            if (matchedNode == null) {
                val actualText = candidates.joinToString(separator = "；").ifEmpty { "未提取到可见作品描述文本" }
                val candidateMessage = candidates.joinToString(separator = "；") { text ->
                    "$text -> ${normalizeText(text)}"
                }.ifEmpty { "未提取到可见作品描述文本" }
                Log.w(TAG, "[Step 6] 文本未匹配: 归一化验证文本=$normalizedVerifyText，被验证desc文本=$actualText")
                return ToolResult.error("验证失败。搜索结果未匹配预期内容。预期归一化文本：$normalizedVerifyText。候选作品文本：$candidateMessage")
            }

            val matchedText = matchedNode.text?.toString()?.trim().orEmpty()
            Log.i(TAG, "[Step 6] 命中搜索结果: $matchedText，点击进入作品页")
            if (!service.humanClickNode(matchedNode)) {
                return popupBlockedError("匹配到作品描述但点击进入作品页失败")
            }
            UiWaitUtils.humanSleep(1.5, 0.3)
            return ToolResult.success(mapOf(
                "matched" to true,
                "matched_text" to matchedText,
                "search_text" to searchQuery,
            ))
        } finally {
            ClawAccessibilityService.recycleNodes(descNodes)
        }
    }

    private fun joinNonBlank(vararg parts: String?): String {
        return parts.mapNotNull { it?.trim()?.takeIf { value -> value.isNotEmpty() } }
            .joinToString("")
    }

    private fun resolveKeepAliveDaysText(params: Map<String, Any>): String {
        optionalString(params, "keep_alive_days_text", "")
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.let { return it }
        val keepAliveDays = params["keep_alive_days"]
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            ?: throw IllegalArgumentException("Missing required parameter: keep_alive_days_text or keep_alive_days")
        val normalizedDays = keepAliveDays.removeSuffix(".0")
        return if (normalizedDays.endsWith("天")) normalizedDays else "$normalizedDays 天"
    }

    private fun optionalBoolean(params: Map<String, Any>, key: String, defaultValue: Boolean): Boolean {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> value.toString().equals("true", ignoreCase = true)
        }
    }

    private fun resultDataMap(result: ToolResult): Map<String, Any?> {
        val data = result.data
        return when (data) {
            is Map<*, *> -> data.entries.associate { it.key.toString() to it.value }
            null -> emptyMap()
            else -> mapOf("result" to data)
        }
    }

    private fun matchContent(extractedText: String, expectedPublishedText: String): Boolean {
        val normalizedExtracted = normalizeText(extractedText)
        val normalizedVerify = normalizeText(expectedPublishedText)
        if (normalizedExtracted.isEmpty() || normalizedVerify.isEmpty()) return false
        if (kotlin.math.abs(normalizedExtracted.length - normalizedVerify.length) > 3) return false

        return normalizedExtracted.contains(normalizedVerify) || normalizedVerify.contains(normalizedExtracted)
    }

    private fun normalizeText(text: String): String {
        return text
            .replace("[\\s\\u00A0\\u1680\\u180E\\u2000-\\u200F\\u2028\\u2029\\u202F\\u205F\\u2060\\u3000\\uFEFF]+".toRegex(), "")
            .replace("[，,。.;；:：#【】\\[\\]（）()\"'`·|/\\\\_-]+".toRegex(), "")
            .lowercase()
    }

}
