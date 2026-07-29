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
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.DouyinPageDetector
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
 * 对当前抖音视频发表评论。
 *
 * 流程：
 *   1. 采集视频截图 + 文字摘要（评论框打开前）
 *   2. 点击评论按钮（comment_container）打开评论面板
 *   3. 用视觉模型生成评论（或使用用户指定评论）
 *   4. 调用 InputTextTool 写入评论文字（id=ead）
 *   5. 点击「发送」按钮（eej）提交
 */
class CommentVideoTool : BaseTool() {

    companion object {
        private const val TAG = "CommentVideo"
        private const val SCREENSHOT_MAX_WIDTH    = 720
        private const val SCREENSHOT_JPEG_QUALITY = 80

        private const val SYSTEM_PROMPT_BASE =
            "你是一个抖音用户，正在给视频写评论。根据视频截图和文字内容，生成一条自然、真实、友善的中文评论。\n" +
            "要求：\n" +
            "1. 评论长度 10~50 字，口语化，有真实感\n" +
            "2. 内容与视频主题高度相关，表达感受或具体观点\n" +
            "3. 不使用 emoji，不夸张，不像广告\n" +
            "4. 只输出评论内容本身，不要任何前缀、标点包裹或解释"
    }

    override fun getName()        = "dy_comment_video"
    override fun getDisplayName() = "抖音-评论视频"

    override fun getDescriptionEN() =
        "Comments on the currently displayed Douyin video. " +
        "Opens the comment panel, generates a contextually appropriate comment using a vision model, " +
        "then submits it. Optionally accepts a custom comment via the 'comment' parameter."

    override fun getDescriptionCN() =
        "对当前抖音视频发表评论。\n" +
        "自动打开评论框，根据视频截图和内容生成自然评论（也可通过 comment 参数指定内容），然后提交。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "probability", "number",
            "触发概率 (0.0-1.0)，必填",
            true
        ),
        ToolParameter(
            "comment", "string",
            "指定评论内容。若不填，则根据视频截图和摘要自动生成评论",
            false
        ),
        ToolParameter(
            "comment_strategy", "string",
            "评论生成策略/风格说明，例如「以粉丝口吻夸赞」、「提出一个与视频主题相关的问题」。" +
            "不填则使用默认策略（自然、友善的中文评论）。仅在未指定 comment 时生效。",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val probability = (params["probability"] as? Number)?.toDouble()
            ?: return ToolResult.error("缺少必填参数 probability")

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val roll = java.util.Random().nextDouble()
        if (roll >= probability) {
            Log.i(TAG, "[Comment] 随机值 $roll >= 目标概率 $probability，跳过操作")
            return ToolResult.success(mapOf(
                "action" to "skipped_by_probability",
                "roll" to String.format("%.2f", roll).toDouble(),
                "target" to probability
            ))
        }

        // 状态验证
        val currentPageStr = DouyinPageDetector.detect(service)
        val type = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }
        val allowedPages = listOf(
            DouyinPageDetector.PageType.FEED_VIDEO,
            DouyinPageDetector.PageType.FEED_AD,
            DouyinPageDetector.PageType.SEARCH_VIDEO,
            DouyinPageDetector.PageType.FEED_COMMENT_PANEL
        )
        if (type !in allowedPages) {
            return ToolResult.error("当前页面 [${type.displayName}] 不支持发表评论。请确保处于：推荐·短视频、推荐·广告、搜索流·视频 或 推荐·评论面板。")
        }

        val screenW    = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH    = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        val screenRect = Rect(0, 0, screenW, screenH)
        val rightSideX = (screenW * 0.60).toInt()

        // ── Step 1: 采集截图 + 摘要（如果是从评论面板发出的，摘要可能包含评论内容，这也是正常的）────────
        val bitmap  = service.takeScreenshot(2000L, SCREENSHOT_MAX_WIDTH)
        val summary = service.getScreenSummary()
        Log.i(TAG, "[Comment] 截图=${bitmap != null}  摘要长度=${summary?.length ?: 0}")

        // ── Step 2: 点击评论按钮（如果已经在评论面板，则跳过此步）──────────
        if (type != DouyinPageDetector.PageType.FEED_COMMENT_PANEL) {
            val btnNodes = service.findNodesById(DouyinResIds.FEED_COMMENT_BTN_ID)
            var clicked = false
            try {
                for (node in btnNodes) {
                    val b = Rect(); node.getBoundsInScreen(b)
                    if (!Rect.intersects(b, screenRect)) continue
                    if (b.centerX() < rightSideX) continue

                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    Log.i(TAG, "[Comment] 点击评论按钮 bounds=$b ok=$ok")
                    if (ok) { clicked = true; break }

                    val tapOk = service.performTap(b.centerX(), b.centerY())
                    Log.i(TAG, "[Comment] tap fallback ok=$tapOk")
                    if (tapOk) { clicked = true; break }
                }
            } finally {
                ClawAccessibilityService.recycleNodes(btnNodes)
            }
            if (!clicked) return ToolResult.error("未找到评论按钮（${DouyinResIds.FEED_COMMENT_BTN_ID}）")
            
            // 等待评论面板动画完成
            Thread.sleep(800)
        } else {
            Log.i(TAG, "[Comment] 已在评论面板，跳过点击评论按钮步骤")
        }

        // ── Step 3.5: 点击输入框（ead），触发键盘弹出 ────────────────────
        val inputHintNodes = service.findNodesById(DouyinResIds.COMMENT_INPUT_ID)
        try {
            for (node in inputHintNodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[Comment] 点击输入框 bounds=$b ok=$ok")
                if (ok) break
                service.performTap(b.centerX(), b.centerY())
                break
            }
        } finally {
            ClawAccessibilityService.recycleNodes(inputHintNodes)
        }
        Thread.sleep(500) // 等待键盘弹出

        // ── Step 4: 生成或接收评论内容 ───────────────────────────────────
        val strategy    = (params["comment_strategy"] as? String)?.takeIf { it.isNotBlank() }
        val commentText = (params["comment"] as? String)?.takeIf { it.isNotBlank() }
            ?: generateComment(bitmap, summary, strategy)
        Log.i(TAG, "[Comment] 评论内容: $commentText")

        // ── Step 5: 通过 InputTextTool 写入评论 ──────────────────────────
        val inputResult = InputTextTool().execute(mapOf("text" to commentText))
        Log.i(TAG, "[Comment] InputTextTool 结果: success=${inputResult.isSuccess} ${inputResult.data ?: inputResult.error}")
        if (!inputResult.isSuccess) return ToolResult.error("评论写入失败: ${inputResult.error}")

        Thread.sleep(500) // 等待发送按钮激活

        // ── Step 6: 点击「发送」按钮（eej）─────────────────────────────
        // 若发送按钮仍 disabled，说明 ACTION_SET_TEXT 未触发抖音文字监听器，
        // 强制走剪贴板粘贴一次再重试。
        if (!isSendEnabled(service, screenRect, screenW)) {
            Log.w(TAG, "[Comment] 发送按钮未激活，尝试剪贴板粘贴兜底")
            InputTextTool().execute(mapOf("text" to commentText, "id" to DouyinResIds.COMMENT_INPUT_ID))
            Thread.sleep(500)
        }

        val sent = clickSend(service, screenRect, screenW)
        if (!sent) return ToolResult.error("评论已输入，但发送失败（未找到发送按钮）")

        // ── Step 7: 按返回键关闭评论面板，回到推荐流 ────────────────────
        Thread.sleep(800) // 等待发送动画完成
        service.pressBack()
        Log.i(TAG, "[Comment] 已按返回键关闭评论面板")

        return ToolResult.success(mapOf(
            "action"  to "commented",
            "comment" to commentText,
            "summary" to (summary ?: ""),
        ))
    }

    // ── 生成评论 ──────────────────────────────────────────────────────────

    private fun generateComment(bitmap: Bitmap?, summary: String?, strategy: String? = null): String {
        return try {
            val skillConfig = appViewModel.getSkillAgentConfig()
            val llmClient   = LlmClientFactory.create(skillConfig)

            val systemPrompt = if (!strategy.isNullOrBlank()) {
                "$SYSTEM_PROMPT_BASE\n\n【评论策略】$strategy"
            } else {
                SYSTEM_PROMPT_BASE
            }

            val prompt = buildString {
                appendLine("请根据以下视频内容生成一条评论：")
                if (!summary.isNullOrBlank()) {
                    appendLine()
                    appendLine("【屏幕文字】")
                    appendLine(summary.take(300))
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
            val result = llmResp.text?.trim()?.take(100) ?: "很棒的视频！"
            CallTracer.recordSub("comment_video.gen_comment", subStart, mapOf(
                "preview" to result.take(50),
            ))

            Log.i(TAG, "[Comment] LLM生成(strategy=${strategy ?: "default"}): $result")
            result
        } catch (e: Exception) {
            Log.e(TAG, "[Comment] LLM生成失败: ${e.message}")
            "很棒的视频！"
        }
    }

    // ── 检查发送按钮是否激活 ──────────────────────────────────────────────

    private fun isSendEnabled(
        service: ClawAccessibilityService,
        screenRect: Rect,
        screenW: Int
    ): Boolean {
        val rightSideX = (screenW * 0.60).toInt()
        val nodes = service.findNodesById(DouyinResIds.COMMENT_SEND_BTN_ID)
        try {
            for (node in nodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                if (b.centerX() < rightSideX) continue
                return node.isEnabled
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
        return false
    }

    // ── 点击发送按钮 ──────────────────────────────────────────────────────

    /**
     * 通过 resource-id eej 查找「发送」按钮（文字写入后按钮变为 enabled=true），
     * 过滤屏幕内 + 右侧区域后点击。
     */
    private fun clickSend(
        service: ClawAccessibilityService,
        screenRect: Rect,
        screenW: Int
    ): Boolean {
        val rightSideX = (screenW * 0.60).toInt()

        // 优先用 resource-id 定位（更精准）
        val sendNodes = service.findNodesById(DouyinResIds.COMMENT_SEND_BTN_ID)
        try {
            for (node in sendNodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                if (b.centerX() < rightSideX) continue
                if (!node.isEnabled) {
                    Log.d(TAG, "[Comment] 发送按钮 disabled，跳过 bounds=$b")
                    continue
                }

                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[Comment] 点击发送(${DouyinResIds.COMMENT_SEND_BTN_ID}) ok=$ok bounds=$b")
                if (ok) return true

                val tapOk = service.performTap(b.centerX(), b.centerY())
                Log.i(TAG, "[Comment] 发送 tap fallback ok=$tapOk")
                if (tapOk) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(sendNodes)
        }

        // 兜底：用文字查找（isEnabled=true）
        val textNodes = service.findNodesByText("发送")
        try {
            for (node in textNodes) {
                val b = Rect(); node.getBoundsInScreen(b)
                if (!Rect.intersects(b, screenRect)) continue
                if (b.centerX() < rightSideX) continue
                if (!node.isEnabled) continue

                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                Log.i(TAG, "[Comment] 点击发送(text) ok=$ok bounds=$b")
                if (ok) return true

                val tapOk = service.performTap(b.centerX(), b.centerY())
                if (tapOk) return true
            }
        } finally {
            ClawAccessibilityService.recycleNodes(textNodes)
        }

        Log.w(TAG, "[Comment] 未找到可点击的发送按钮")
        return false
    }

    // ── 截图编码 ──────────────────────────────────────────────────────────

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
