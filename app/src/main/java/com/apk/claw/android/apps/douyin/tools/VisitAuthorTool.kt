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
 * 访问博主主页工具（visit_author）。
 *
 * 流程：
 *   1. 点击当前推荐流视频的博主头像，进入博主主页
 *   2. 收集博主基本信息（截图 + 文字摘要）
 *   3. [可选] 发送私信：若未关注则先关注，再点击「私信」按钮，
 *      用视觉模型生成私信内容后通过 InputTextTool 写入并发送
 */
class VisitAuthorTool : BaseTool() {

    companion object {
        private const val TAG = "VisitAuthor"

        private const val SCREENSHOT_MAX_WIDTH    = 720
        private const val SCREENSHOT_JPEG_QUALITY = 80

        private const val SYSTEM_PROMPT_BASE =
            "你是一个抖音用户，正在给博主发送私信。根据博主主页截图和文字信息，生成一条自然、真实、友善的中文私信。\n" +
            "要求：\n" +
            "1. 私信长度 20~80 字，口语化，有真实感\n" +
            "2. 内容与博主发布的内容或风格相关，表达真诚的兴趣、赞赏或互动意愿\n" +
            "3. 不使用 emoji，不夸张，不像广告或营销\n" +
            "4. 只输出私信内容本身，不要任何前缀、标点包裹或解释"
    }

    override fun getName()        = "dy_visit_author"
    override fun getDisplayName() = "抖音-访问博主主页"

    override fun getDescriptionEN() =
        "Clicks the current video author's avatar to visit their profile page, " +
        "collects their profile info (name, fans, bio), and optionally sends a direct message. " +
        "If send_message=true and the author is not yet followed, follows first then sends DM. " +
        "Must be called when a feed_video, feed_ad, or author_profile is currently displayed."

    override fun getDescriptionCN() =
        "点击当前视频的博主头像，进入博主主页，收集博主基本信息（昵称、粉丝数、简介等）。\n" +
        "可选：自动发送私信——如未关注则先关注再发送，私信内容由视觉模型结合主页截图和策略参数生成。\n" +
        "调用前请确保当前页面是推荐流短视频（feed_video）、广告（feed_ad）或博主主页（author_profile）。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "probability", "number",
            "发私信的触发概率 (0.0-1.0)。若 send_message=true 则必填。",
            false
        ),
        ToolParameter(
            "send_message", "boolean",
            "是否发送私信。true = 发送私信（未关注则先关注）；false（默认）= 仅收集博主信息后返回",
            false
        ),
        ToolParameter(
            "message_strategy", "string",
            "私信生成策略，例如「以合作意向询问」、「以粉丝身份表达喜爱」。" +
            "不填则使用默认策略（自然、友善的中文私信）。仅在 send_message=true 时生效。",
            false
        )
    )

    // ── 主执行逻辑 ────────────────────────────────────────────────────────

    override fun execute(params: Map<String, Any>): ToolResult {
        val sendMessage = when (val v = params["send_message"]) {
            is Boolean -> v
            is String  -> v.equals("true", ignoreCase = true)
            else       -> false
        }

        val probability = (params["probability"] as? Number)?.toDouble()
        if (sendMessage && probability == null) {
            return ToolResult.error("当 send_message=true 时，必须提供 probability 参数")
        }

        val messageStrategy = (params["message_strategy"] as? String)?.takeIf { it.isNotBlank() }

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val screenW    = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH    = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        val screenRect = Rect(0, 0, screenW, screenH)

        // 状态验证
        val currentPageStr = DouyinPageDetector.detect(service)
        var pageType = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }
        val allowedPages = listOf(
            DouyinPageDetector.PageType.FEED_VIDEO,
            DouyinPageDetector.PageType.FEED_AD,
            DouyinPageDetector.PageType.SEARCH_VIDEO,
            DouyinPageDetector.PageType.AUTHOR_PROFILE
        )
        if (pageType !in allowedPages) {
            return ToolResult.error("当前页面 [${pageType.displayName}] 不支持此操作。请确保处于：推荐·短视频、推荐·广告、搜索流·视频 或 博主主页 页面。")
        }

        // ── Step 1: 进入博主主页 ─────────────────────────────────────────
        if (pageType != DouyinPageDetector.PageType.AUTHOR_PROFILE) {
            val avatarNode = findAvatarNode(service, screenRect, screenW)
            if (avatarNode == null) {
                return ToolResult.error("当前博主正在直播，当前系统不支持这种情况，发私信，浏览博主主页，可以直接告知用户，系统暂时不支持，该功能正在开发中")
            }

            val avatarClicked = performClickAvatar(service, avatarNode)
            if (!avatarClicked) {
                return ToolResult.error("点击博主头像失败")
            }
            Log.i(TAG, "[Step1] 已点击博主头像，等待主页加载")

            // 尝试返回逻辑：如果点击后进入了错误的页面（如直播间、详情页），尝试通过返回键找回主页
            var success = false
            for (i in 1..2) {
                Thread.sleep(1500)
                val nextTypeStr = DouyinPageDetector.detect(service)
                pageType = try { 
                    DouyinPageDetector.PageType.valueOf(nextTypeStr.uppercase()) 
                } catch(e: Exception) { 
                    DouyinPageDetector.PageType.UNKNOWN 
                }
                if (pageType == DouyinPageDetector.PageType.AUTHOR_PROFILE) {
                    success = true
                    break
                }
                Log.w(TAG, "[Step1] 第 $i 次检测：未进入主页 (当前: ${pageType.displayName})，点击返回并再次尝试检测")
                service.pressBack()
            }

            if (!success) {
                return ToolResult.error("尝试两次返回后仍无法进入博主主页，当前页面：${pageType.displayName}")
            }
        } else {
            Log.i(TAG, "[Step1] 当前已处于博主主页，直接开始收集信息")
        }

        // ── Step 2: 收集博主信息 ─────────────────────────────────────────
        val profileBitmap  = service.takeScreenshot(2000L, SCREENSHOT_MAX_WIDTH)
        val profileSummary = service.getScreenSummary()
        Log.i(TAG, "[Step2] 博主摘要=${profileSummary?.take(150)}")

        if (!sendMessage) {
            service.pressBack()
            return ToolResult.success(mapOf(
                "action"          to "visited",
                "profile_summary" to (profileSummary?.take(600) ?: ""),
            ))
        }

        // ── Step 2.5: 概率校验（仅针对发私信） ──────────────────────────
        val roll = java.util.Random().nextDouble()
        if (roll >= probability!!) {
            Log.i(TAG, "[VisitAuthor] 随机值 $roll >= 目标概率 $probability，跳过发私信操作")
            service.pressBack()
            return ToolResult.success(mapOf(
                "action"          to "visited_but_dm_skipped",
                "reason"          to "skipped_by_probability",
                "roll"            to String.format("%.2f", roll).toDouble(),
                "target"          to probability,
                "profile_summary" to (profileSummary?.take(600) ?: ""),
            ))
        }

        // ── Step 3: 检查关注状态，未关注则先关注 ────────────────────────
        val isFollowing = checkIsFollowing(service)
        Log.i(TAG, "[Step3] 已关注=$isFollowing")
        if (!isFollowing) {
            val followed = clickFollow(service, screenRect)
            Log.i(TAG, "[Step3] 关注操作结果=$followed")
            if (followed) Thread.sleep(1000)
        }

        // ── Step 4: 点击「私信」按钮 ────────────────────────────────────
        val dmClicked = clickDirectMessage(service, screenRect)
        if (!dmClicked) {
            service.pressBack()
            return ToolResult.error("未找到私信按钮（尝试了「私信」「发私信」「发送私信」）")
        }
        Log.i(TAG, "[Step4] 已点击私信按钮")
        Thread.sleep(1000)

        // ── Step 5: 点击私信输入框，触发键盘 ────────────────────────────
        clickMessageInput(service, screenRect)
        Thread.sleep(500)

        // ── Step 6: 生成私信内容 ─────────────────────────────────────────
        val messageText = generateMessage(profileBitmap, profileSummary, messageStrategy)
        Log.i(TAG, "[Step6] 私信内容: $messageText")

        // ── Step 7: 通过 InputTextTool 写入 ─────────────────────────────
        val inputResult = InputTextTool().execute(mapOf("text" to messageText))
        Log.i(TAG, "[Step7] 写入结果: success=${inputResult.isSuccess} ${inputResult.data ?: inputResult.error}")
        if (!inputResult.isSuccess) {
            service.pressBack()
            service.pressBack()
            return ToolResult.error("私信写入失败: ${inputResult.error}")
        }
        Thread.sleep(500)

        // ── Step 8: 点击发送 ─────────────────────────────────────────────
        val sent = clickSend(service, screenRect)

        Thread.sleep(600)
        service.pressBack() // 关闭私信界面
        Thread.sleep(300)
        service.pressBack() // 返回推荐流

        return if (sent) {
            ToolResult.success(mapOf(
                "action"          to "sent_dm",
                "message"         to messageText,
                "profile_summary" to (profileSummary?.take(300) ?: ""),
            ))
        } else {
            ToolResult.error("私信已输入但发送失败（未找到可点击的发送按钮）")
        }
    }

    // ── 查找并点击博主头像 ────────────────────────────────────────────────

    private fun findAvatarNode(
        service: ClawAccessibilityService,
        screenRect: Rect,
        screenW: Int
    ): AccessibilityNodeInfo? {
        // 在推荐流中，博主头像通常在右侧互动栏
        val leftSideX = screenW / 2
        val nodes = service.findNodesById(DouyinResIds.FEED_AVATAR_ID)
        for (node in nodes) {
            val b = Rect(); node.getBoundsInScreen(b)
            if (!Rect.intersects(b, screenRect)) continue
            // 确保是右侧的头像
            if (b.centerX() < leftSideX) continue
            return node // 注意：调用者负责回收
        }
        ClawAccessibilityService.recycleNodes(nodes)
        return null
    }

    private fun performClickAvatar(
        service: ClawAccessibilityService,
        node: AccessibilityNodeInfo
    ): Boolean {
        return try {
            val b = Rect(); node.getBoundsInScreen(b)
            val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            Log.i(TAG, "[Avatar] click ok=$ok bounds=$b")
            if (ok) true else service.performTap(b.centerX(), b.centerY())
        } finally {
            ClawAccessibilityService.recycleNodes(listOf(node))
        }
    }

    // ── 检查是否已关注 ────────────────────────────────────────────────────

    private fun checkIsFollowing(service: ClawAccessibilityService): Boolean {
        // 主页关注按钮 u5x，text 为 "关注" 表示未关注
        val nodes = service.findNodesById(DouyinResIds.PROFILE_FOLLOW_BTN_ID)
        try {
            for (node in nodes) {
                val text = node.text?.toString() ?: ""
                if (text == "关注") return false
                if (text.contains("已关注") || text.contains("互关")) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    // ── 点击关注按钮 ──────────────────────────────────────────────────────

    private fun clickFollow(
        service: ClawAccessibilityService,
        screenRect: Rect
    ): Boolean {
        val nodes = service.findNodesById(DouyinResIds.PROFILE_FOLLOW_BTN_ID)
        try {
            for (node in nodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                val text = node.text?.toString() ?: ""
                if (text != "关注") return false // 已经是关注状态
                
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[Follow] click ok=$ok bounds=$b text=$text")
                if (ok) return true
                return service.performTap(b.centerX(), b.centerY())
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    // ── 点击「私信」按钮 ─────────────────────────────────────────────────

    private fun clickDirectMessage(
        service: ClawAccessibilityService,
        screenRect: Rect
    ): Boolean {
        // 优先尝试 ID
        val nodesById = service.findNodesById(DouyinResIds.PROFILE_DM_BTN_ID)
        try {
            for (node in nodesById) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[DM] 点击 ID(${DouyinResIds.PROFILE_DM_BTN_ID}) ok=$ok bounds=$b")
                if (ok) return true
                if (service.performTap(b.centerX(), b.centerY())) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodesById)
        }

        // 兜底：尝试文字
        for (text in listOf("发私信", "私信", "发送私信")) {
            val nodes = service.findNodesByText(text)
            try {
                for (node in nodes) {
                    val b = Rect(); node.getBoundsInScreen(b)
                    if (!Rect.intersects(b, screenRect)) continue
                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    Log.i(TAG, "[DM] 点击文字「$text」ok=$ok bounds=$b")
                    if (ok) return true
                    if (service.performTap(b.centerX(), b.centerY())) return true
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
        return false
    }

    // ── 点击私信输入框，触发键盘 ─────────────────────────────────────────

    private fun clickMessageInput(
        service: ClawAccessibilityService,
        screenRect: Rect
    ) {
        // 优先尝试 ID
        val nodesById = service.findNodesById(DouyinResIds.CHAT_INPUT_ID)
        try {
            for (node in nodesById) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[DM] 点击输入框 ID ok=$ok bounds=$b")
                if (ok) return
                if (service.performTap(b.centerX(), b.centerY())) return
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodesById)
        }

        // 兜底：尝试常见 hint
        for (hint in listOf("发条消息", "说点什么", "输入消息", "请输入")) {
            val nodes = service.findNodesByText(hint)
            try {
                for (node in nodes) {
                    val b = Rect(); node.getBoundsInScreen(b)
                    if (!Rect.intersects(b, screenRect)) continue
                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    Log.i(TAG, "[DM] 点击输入框「$hint」ok=$ok bounds=$b")
                    if (ok) return
                    service.performTap(b.centerX(), b.centerY())
                    return
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
    }

    // ── 点击发送按钮 ──────────────────────────────────────────────────────

    private fun clickSend(
        service: ClawAccessibilityService,
        screenRect: Rect
    ): Boolean {
        // 优先尝试 ID
        val nodesById = service.findNodesById(DouyinResIds.CHAT_SEND_BTN_ID)
        try {
            for (node in nodesById) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                if (!node.isEnabled) continue
                
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[DM] 点击发送 ID ok=$ok bounds=$b")
                if (ok) return true
                if (service.performTap(b.centerX(), b.centerY())) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodesById)
        }

        // 兜底：尝试文字
        val nodes = service.findNodesByText("发送")
        try {
            for (node in nodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                if (!node.isEnabled) continue
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[DM] 点击发送文字 ok=$ok bounds=$b")
                if (ok) return true
                if (service.performTap(b.centerX(), b.centerY())) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    // ── 生成私信内容 ──────────────────────────────────────────────────────

    private fun generateMessage(
        bitmap: Bitmap?,
        summary: String?,
        strategy: String?
    ): String {
        return try {
            val skillConfig = appViewModel.getSkillAgentConfig()
            val llmClient   = LlmClientFactory.create(skillConfig)

            val systemPrompt = if (!strategy.isNullOrBlank()) {
                "$SYSTEM_PROMPT_BASE\n\n【私信策略】$strategy"
            } else {
                SYSTEM_PROMPT_BASE
            }

            val prompt = buildString {
                appendLine("请根据以下博主主页信息，生成一条私信：")
                if (!summary.isNullOrBlank()) {
                    appendLine()
                    appendLine("【博主主页文字摘要】")
                    appendLine(summary.take(400))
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
            val result = llmResp.text?.trim()?.take(150) ?: "你好，我是你的粉丝，非常喜欢你的内容！"
            CallTracer.recordSub("visit_author.gen_message", subStart, mapOf(
                "preview" to result.take(50),
            ))

            Log.i(TAG, "[DM] LLM生成(strategy=${strategy ?: "default"}): $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "[DM] LLM生成失败: ${e.message}")
            "你好，我是你的粉丝，非常喜欢你的内容！"
        }
    }

    // ── 截图编码 ──────────────────────────────────────────────────────────

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
