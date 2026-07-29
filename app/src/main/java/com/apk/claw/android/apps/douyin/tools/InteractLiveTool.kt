package com.apk.claw.android.apps.douyin.tools

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.InputTextTool
import dev.langchain4j.data.message.ImageContent
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.TextContent
import dev.langchain4j.data.message.UserMessage
import java.io.ByteArrayOutputStream

/**
 * 直播间互动工具（interact_live）。
 *
 * 流程：
 *   1. 若当前在推荐流直播预览，点击进入直播间；若已在直播间，则直接开始。
 *   2. 收集直播间内容（截图 + 文字摘要）。
 *   3. 停留观看指定时长。
 *   4. 根据视觉模型和策略生成评论，点击输入框并发送。
 *   5. 处理直播间限制（如需关注才能评论）的尝试修复逻辑。
 */
class InteractLiveTool : BaseTool() {

    companion object {
        private const val TAG = "InteractLive"

        private const val SCREENSHOT_MAX_WIDTH    = 720
        private const val SCREENSHOT_JPEG_QUALITY = 80

        private const val SYSTEM_PROMPT_BASE =
            "你是一个抖音直播间的观众。请根据直播间截图和文字摘要，生成一条简短、自然、友善的中文弹幕评论。\n" +
            "要求：\n" +
            "1. 评论长度 5~20 字，口语化，像真实观众发出的弹幕\n" +
            "2. 内容需与当前直播内容相关，可以是提问、夸赞或回应主播\n" +
            "3. 不使用 emoji，不使用营销词汇\n" +
            "4. 只输出评论内容本身，不要解释"
    }

    override fun getName()        = "dy_interact_live"
    override fun getDisplayName() = "抖音-直播间互动"

    override fun getDescriptionEN() =
        "Enters a live room from a preview or interacts with an already active live room. " +
        "Includes watching for a specified duration and sending a generated comment. " +
        "Automatically handles cases where following is required to comment."

    override fun getDescriptionCN() =
        "从推荐流直播预览进入直播间，或直接在直播间内进行互动。\n" +
        "包含停留观看和自动发送评论功能。如果评论受限（如需关注），会尝试自动点击关注后重试。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "probability", "number",
            "触发概率 (0.0-1.0)，必填",
            true
        ),
        ToolParameter(
            "dwell_seconds", "integer",
            "在直播间停留观看的时间（秒），默认 -1。-1 表示停留不退出；0 或正数表示观看指定时长后自动退出。",
            false
        ),
        ToolParameter(
            "send_comment", "boolean",
            "是否发送评论。true = 发送评论（如受限则先关注）；false（默认）= 仅观看停留。",
            false
        ),
        ToolParameter(
            "comment_strategy", "string",
            "评论生成策略，例如「以提问形式互动」、「针对主播颜值夸赞」。" +
            "仅在 send_comment=true 时生效。若不填则使用默认策略。",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val probability = (params["probability"] as? Number)?.toDouble()
            ?: return ToolResult.error("缺少必填参数 probability")

        val dwellSeconds = optionalInt(params, "dwell_seconds", -1)
        val sendComment = when (val v = params["send_comment"]) {
            is Boolean -> v
            is String -> v.toBoolean()
            else -> false
        }
        val commentStrategy = params["comment_strategy"]?.toString()

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val roll = java.util.Random().nextDouble()
        if (roll >= probability) {
            Log.i(TAG, "[InteractLive] 随机值 $roll >= 目标概率 $probability，跳过操作")
            return ToolResult.success(mapOf(
                "action" to "skipped_by_probability",
                "roll" to String.format("%.2f", roll).toDouble(),
                "target" to probability
            ))
        }

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        val screenRect = Rect(0, 0, screenW, screenH)

        val currentPageStr = DouyinPageDetector.detect(service)
        var pageType = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }

        // ── Step 1: 页面校验与进入逻辑 ─────────────────────────────────────
        
        // 增加对误识别情况的友好拦截
        if (pageType == DouyinPageDetector.PageType.FEED_VIDEO || pageType == DouyinPageDetector.PageType.SEARCH_VIDEO) {
            return ToolResult.error("当前视频属于推荐流视频，可能当前主播正在直播 误识别为直播，不对，建议继续向下刷视频")
        }

        if (pageType == DouyinPageDetector.PageType.FEED_LIVE_PREVIEW) {
            val entryClicked = clickLivePreviewEntry(service, screenRect)
            if (!entryClicked) {
                return ToolResult.error("在推荐流预览中点击进入直播间失败")
            }
            Log.i(TAG, "[Step1] 已点击预览卡片，等待直播间加载")
            Thread.sleep(3000) // 等待直播间加载
            val nextTypeStr = DouyinPageDetector.detect(service)
            pageType = try { 
                DouyinPageDetector.PageType.valueOf(nextTypeStr.uppercase()) 
            } catch(e: Exception) { 
                DouyinPageDetector.PageType.UNKNOWN 
            }
        }

        if (pageType != DouyinPageDetector.PageType.LIVE_ROOM) {
            return ToolResult.error("当前页面 [${pageType.displayName}] 不是直播间，请确保处于直播预览或直播间内。")
        }

        // ── Step 2: 收集内容 ─────────────────────────────────────────────
        val liveBitmap = if (sendComment) service.takeScreenshot(2000L, SCREENSHOT_MAX_WIDTH) else null
        val liveSummary = service.getScreenSummary()
        Log.i(TAG, "[Step2] 直播间内容已收集")

        // ── Step 3: 评论逻辑 (先评论) ───────────────────────────────────────────
        var commentText: String? = null
        if (sendComment) {
            val generated = generateLiveComment(liveBitmap, liveSummary, commentStrategy)
            Log.i(TAG, "[Step3] 生成弹幕: $generated")

            val commentSent = performLiveComment(service, screenRect, generated)
            if (!commentSent) {
                return ToolResult.error("在直播间发送评论失败（可能由于权限限制且自动关注尝试无效）")
            }
            commentText = generated
        }

        // ── Step 4: 观看停留 (再停留) ───────────────────────────────────────────
        if (dwellSeconds > 0) {
            Log.i(TAG, "[Step4] 观看停留 ${dwellSeconds}s")
            Thread.sleep(dwellSeconds * 1000L)
        }

        // ── Step 5: 自动退出 (仅当 dwell_seconds != -1 时) ────────────────
        if (dwellSeconds != -1) {
            Log.i(TAG, "[Step5] 停留时间结束，自动退出直播间")
            service.pressBack()
            Thread.sleep(500)
        }

        return ToolResult.success(buildMap {
            put("action",        if (sendComment) "interacted" else "watched")
            put("dwell_seconds", dwellSeconds)
            put("comment_sent",  commentText != null)
            if (commentText != null) put("comment", commentText)
            put("summary", liveSummary ?: "")
        })
    }

    private fun clickLivePreviewEntry(service: ClawAccessibilityService, screenRect: Rect): Boolean {
        // 尝试点击推荐流中的直播卡片
        val nodes = service.findNodesById(DouyinResIds.FEED_LIVE_PREVIEW_TEXT_ID)
        try {
            for (node in nodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (Rect.intersects(b, screenRect)) {
                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (ok) return true
                    return service.performTap(b.centerX(), b.centerY())
                }
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    private fun performLiveComment(service: ClawAccessibilityService, screenRect: Rect, text: String): Boolean {
        // 1. 点击评论输入入口
        val entryClicked = clickCommentEntry(service, screenRect)
        if (!entryClicked) return false
        Thread.sleep(2000)

        // 2. 检查键盘上方的输入框是否出现
        var inputField = findNodeByFullId(service, DouyinResIds.LIVE_ROOM_POPUP_INPUT_ID, screenRect)
        if (inputField == null) {
            Log.w(TAG, "[Comment] 未找到键盘输入框，可能受限，尝试点击关注")
            // 尝试找“关注”按钮点击
            if (tryFollowInLiveRoom(service, screenRect)) {
                Thread.sleep(1500)
                // 关注后再次尝试点击入口
                if (clickCommentEntry(service, screenRect)) {
                    Thread.sleep(1000)
                    inputField = findNodeByFullId(service, DouyinResIds.LIVE_ROOM_POPUP_INPUT_ID, screenRect)
                }
            }
        }

        if (inputField == null) {
            Log.e(TAG, "[Comment] 即使尝试关注后仍无法打开输入框")
            return false
        }

        // 3. 输入并发送
        return try {
            val inputOk = InputTextTool().execute(mapOf("text" to text)).isSuccess
            if (!inputOk) return false
            Thread.sleep(500)

            // 点击发送按钮：通过文字“发送”进行点击
            val sendNodes = service.findNodesByText("发送")
            var sent = false
            try {
                for (node in sendNodes) {
                    val b = Rect(); node.getBoundsInScreen(b)
                    if (Rect.intersects(b, screenRect) && node.isClickable) {
                        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        sent = true
                        break
                    }
                }
            } finally {
                ClawAccessibilityService.recycleNodes(sendNodes)
            }

            if (!sent) {
                // 兜底：如果文字按钮没找到，尝试点击输入框右侧位置
                val b = Rect(); inputField.getBoundsInScreen(b)
                service.performTap(screenRect.right - 50, b.centerY())
                sent = true
            }
            sent
        } finally {
            ClawAccessibilityService.recycleNodes(listOf(inputField))
        }
    }

    private fun clickCommentEntry(service: ClawAccessibilityService, screenRect: Rect): Boolean {
        val nodes = service.findNodesById(DouyinResIds.LIVE_ROOM_CHAT_INPUT_ID)
        try {
            for (node in nodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (Rect.intersects(b, screenRect)) {
                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (ok) return true
                    if (service.performTap(b.centerX(), b.centerY())) return true
                }
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    private fun findNodeByFullId(service: ClawAccessibilityService, fullId: String, screenRect: Rect): AccessibilityNodeInfo? {
        val nodes = service.findNodesById(fullId)
        for (node in nodes) {
            val b = Rect(); node.getBoundsInScreen(b)
            if (Rect.intersects(b, screenRect)) return node
        }
        ClawAccessibilityService.recycleNodes(nodes)
        return null
    }

    private fun tryFollowInLiveRoom(service: ClawAccessibilityService, screenRect: Rect): Boolean {
        // 尝试通过 ID 找关注按钮
        val nodesById = service.findNodesById(DouyinResIds.LIVE_ROOM_FOLLOW_BTN_ID)
        try {
            for (node in nodesById) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (Rect.intersects(b, screenRect)) {
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return true
                }
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodesById)
        }

        // 尝试通过文字找关注
        val nodesByText = service.findNodesByText("关注")
        try {
            for (node in nodesByText) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (Rect.intersects(b, screenRect) && b.centerY() < screenRect.height() * 0.3) { // 关注通常在顶部
                    service.performTap(b.centerX(), b.centerY())
                    return true
                }
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodesByText)
        }
        return false
    }

    private fun generateLiveComment(bitmap: Bitmap?, summary: String?, strategy: String?): String {
        return try {
            val skillConfig = appViewModel.getSkillAgentConfig()
            val llmClient   = LlmClientFactory.create(skillConfig)

            val systemPrompt = if (!strategy.isNullOrBlank()) {
                "$SYSTEM_PROMPT_BASE\n\n【评论策略】$strategy"
            } else {
                SYSTEM_PROMPT_BASE
            }

            val prompt = buildString {
                appendLine("请根据以下直播间信息，生成一条弹幕：")
                if (!summary.isNullOrBlank()) {
                    appendLine("\n【文字摘要】\n${summary.take(400)}")
                }
            }

            val userMessage = if (bitmap != null) {
                UserMessage.from(
                    ImageContent.from(encodeScreenshot(bitmap), "image/jpeg"),
                    TextContent(prompt)
                )
            } else {
                UserMessage.from(prompt)
            }

            val subStart = System.currentTimeMillis()
            val msgList  = listOf(SystemMessage.from(systemPrompt), userMessage)
            val llmResp  = CallTracer.trackLlm(
                model         = skillConfig.modelName,
                hasImageInput = bitmap != null,
                messages      = msgList,
                iteration     = 0,
            ) {
                llmClient.chat(msgList, emptyList())
            }
            val comment = llmResp.text?.trim()?.take(50) ?: "主播很棒！"
            CallTracer.recordSub("interact_live.gen_comment", subStart, mapOf(
                "preview" to comment,
            ))
            comment
        } catch (e: Exception) {
            Log.e(TAG, "[Comment] LLM生成失败: ${e.message}")
            "主播加油！"
        }
    }

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
