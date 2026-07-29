package com.apk.claw.android.apps.game.tools

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Base64
import android.util.Log
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.AgentConfig
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.apps.douyin.utils.DouyinSearchUtils
import com.apk.claw.android.apps.douyin.utils.DouyinWaitUtils
import com.apk.claw.android.apps.douyin.tools.NavigateToTool
import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.ScreenshotScaleUtils
import com.apk.claw.android.utils.UiWaitUtils
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.langchain4j.data.message.ChatMessage
import dev.langchain4j.data.message.ImageContent
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.TextContent
import dev.langchain4j.data.message.UserMessage
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * 进入抖音小游戏的导航工具。
 *
 * 流程：回到抖音推荐流 -> 打开搜索 -> 输入游戏名 -> 点击搜索 -> 点击“小游戏”Tab/节点 ->
 * 通过截图让 VLM 找“玩一玩”按钮坐标并点击。
 */
class EnterDouyinMiniGameTool : BaseTool() {

    companion object {
        private const val TAG = "EnterDouyinMiniGame"
        private const val TOOL_NAME = "game_enter_douyin_mini_game"
        private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"
        private const val SCREENSHOT_MAX_LONG_EDGE = 1024
        private const val SCREENSHOT_JPEG_QUALITY = 82
        private val GSON = Gson()

        private const val SYSTEM_PROMPT = """
你是一个手机界面视觉定位助手。当前任务是在抖音搜索结果页或小游戏详情页中，找到能进入小游戏的入口。

只判断截图，不要输出解释性长文。只输出一个 JSON 对象：
{"found":true,"x":360,"y":1200,"confidence":0.86,"reason":"底部有玩一玩按钮"}
或：
{"found":true,"x":180,"y":820,"confidence":0.78,"reason":"搜索结果中第一个小游戏卡片可点击进入"}
或：
{"found":false,"reason":"没有看到可进入小游戏的入口"}

坐标要求：
- x/y 必须是输入图片内部的像素坐标，不是手机屏幕原始坐标。
- 优先点击明确的“玩一玩”“进入游戏”“开始游戏”“立即玩”按钮。
- 如果没有这些按钮，但搜索结果中第一个结果就是目标小游戏卡片，也可以点击这个卡片的封面、标题或卡片中心位置进入游戏。
- 不要点击广告、直播、视频、商品、用户、话题等非小游戏结果。
- 如果出现支付、充值、登录、实名认证、隐私授权等高风险页面，返回 found=false，并说明原因。
- 如果不确定，不要猜坐标，返回 found=false。
"""
    }

    override fun getName(): String = TOOL_NAME

    override fun getDisplayName(): String = "进入抖音小游戏"

    override fun getDescriptionEN(): String =
        "Navigate Douyin to a mini game by opening the feed, searching the game name, tapping the mini-game tab/text, and using a VLM screenshot to locate and tap the Play button."

    override fun getDescriptionCN(): String =
        "进入指定抖音小游戏：先回到抖音推荐流，打开搜索并输入游戏名，点击“小游戏”节点，再通过截图识别“玩一玩”坐标并点击。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter("game_name", "string", "小游戏名称，默认：超级台球大师", false),
        ToolParameter("play_button_text", "string", "要通过截图识别的进入按钮文案，默认：玩一玩", false),
        ToolParameter("max_play_button_attempts", "number", "截图识别并点击玩一玩按钮的最大尝试次数，默认 3", false),
        ToolParameter("model_name", "string", "可选模型覆盖；为空时使用 App 当前配置的技能模型，例如 gpt-5.5", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val gameName = optionalString(params, "game_name", "超级台球大师").trim().ifEmpty { "超级台球大师" }
        val playButtonText = optionalString(params, "play_button_text", "玩一玩").trim().ifEmpty { "玩一玩" }
        val maxPlayButtonAttempts = optionalInt(params, "max_play_button_attempts", 3).coerceIn(1, 6)
        val baseSkillConfig = appViewModel.getSkillAgentConfig()
        val modelName = optionalString(params, "model_name", "")
            .trim()
            .ifEmpty { baseSkillConfig.modelName }

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行，无法进入抖音小游戏")

        val steps = mutableListOf<Map<String, Any?>>()

        if (!ensureDouyinFeed(service)) {
            return ToolResult.error("无法打开抖音并回到推荐流")
        }
        steps.add(step("feed", true, "已进入抖音推荐流"))

        val searchResult = DouyinSearchUtils.searchFromFeed(
            service = service,
            query = gameName,
            ensureFeed = false,
        )
        steps.addAll(searchResult.steps)
        if (!searchResult.success) {
            return ToolResult.error(searchResult.message)
        }

        if (!clickMiniGameNode(service)) {
            return ToolResult.error("搜索结果页未找到或无法点击 text=小游戏 的节点")
        }
        steps.add(step("click_mini_game_tab", true, "已点击“小游戏”节点"))

        val playResult = clickPlayButtonByVision(
            service = service,
            buttonText = playButtonText,
            maxAttempts = maxPlayButtonAttempts,
            modelName = modelName,
            baseSkillConfig = baseSkillConfig,
        )
        steps.add(step("click_play_button", playResult.success, playResult.message, playResult.extra))
        if (!playResult.success) {
            return ToolResult.error("未能通过截图识别并点击“$playButtonText”：${playResult.message}")
        }

        Thread.sleep(2500L)
        return ToolResult.success(mapOf(
            "status" to "entered_game",
            "game_name" to gameName,
            "play_button_text" to playButtonText,
            "steps" to steps,
            "message" to "已尝试进入抖音小游戏《$gameName》"
        ))
    }

    private data class VisionClickResult(
        val success: Boolean,
        val message: String,
        val extra: Map<String, Any?> = emptyMap(),
    )

    private fun ensureDouyinFeed(service: ClawAccessibilityService): Boolean {
        val currentPkg = service.rootInActiveWindow?.packageName?.toString().orEmpty()
        if (!currentPkg.contains("com.ss.android.ugc.aweme")) {
            Log.i(TAG, "当前不在抖音 pkg=$currentPkg，启动抖音")
            if (!service.openApp(DOUYIN_PKG)) return false
            Thread.sleep(3000L)
        }

        val navResult = NavigateToTool().execute(mapOf("target" to "feed"))
        if (!navResult.isSuccess) {
            Log.w(TAG, "NavigateToTool 回推荐流失败: ${navResult.error}")
            return false
        }
        Thread.sleep(1000L)
        return true
    }


    private fun clickMiniGameNode(service: ClawAccessibilityService): Boolean {
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        Log.i(TAG, "等待并点击搜索结果页 '小游戏' 节点")
        var miniGameTab = UiWaitUtils.waitForFirstVisibleNode(
            timeoutMs = 8000L,
            desc = "搜索结果页-小游戏Tab",
            screenW = screenW,
            screenH = screenH,
        ) {
            service.findNodesByText("小游戏", MatchMode.EXACT)
        }

        if (miniGameTab == null) {
            val healResult = DouyinWaitUtils.dismissPopupsByVlm(logTag = TAG, logContext = "EnterMiniGame/小游戏Tab")
            Log.i(TAG, "小游戏 Tab 未找到后视觉弹窗自愈: status=${healResult.status}, dismissed=${healResult.handled}, steps=${healResult.attemptedSteps}")
            if (healResult.handled) {
                miniGameTab = UiWaitUtils.waitForFirstVisibleNode(
                    timeoutMs = 5000L,
                    desc = "搜索结果页-小游戏Tab-弹窗自愈后重试",
                    screenW = screenW,
                    screenH = screenH,
                ) {
                    service.findNodesByText("小游戏", MatchMode.EXACT)
                }
            }
        }

        if (miniGameTab == null) {
            Log.w(TAG, "未找到 exact text='小游戏' 节点，尝试 DFS 文本点击兜底")
            val clickedByDfs = service.clickByTextDFS("小游戏", Rect(0, 0, screenW, (screenH * 0.45).toInt()))
            if (clickedByDfs) {
                UiWaitUtils.humanSleep(1.5, 0.3)
            }
            return clickedByDfs
        }

        return try {
            val clicked = service.clickNode(miniGameTab)
            if (clicked) {
                UiWaitUtils.humanSleep(1.5, 0.3)
            }
            clicked
        } finally {
            miniGameTab.recycle()
        }
    }

    private fun clickPlayButtonByVision(
        service: ClawAccessibilityService,
        buttonText: String,
        maxAttempts: Int,
        modelName: String,
        baseSkillConfig: AgentConfig,
    ): VisionClickResult {
        val llmClient = LlmClientFactory.create(
            baseSkillConfig.copy(
                modelName = modelName,
                temperature = 0.0,
                thinkingEffort = if (modelName.contains("doubao-seed", ignoreCase = true)) "minimal" else baseSkillConfig.thinkingEffort
            )
        )

        for (attempt in 1..maxAttempts) {
            val rawScreenW = service.getScreenWidth().takeIf { it > 0 }
            val rawScreenH = service.getScreenHeight().takeIf { it > 0 }
            val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
                screenWidth = rawScreenW,
                screenHeight = rawScreenH,
                maxLongEdge = SCREENSHOT_MAX_LONG_EDGE,
            )
            val bitmap = service.takeScreenshot(2500L, targetWidth)
                ?: return VisionClickResult(false, "截图失败")

            val imageWidth = bitmap.width
            val imageHeight = bitmap.height
            val screenW = rawScreenW ?: imageWidth
            val screenH = rawScreenH ?: imageHeight
            val encodedImage: String
            try {
                encodedImage = encodeScreenshot(bitmap)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }

            val prompt = buildString {
                appendLine("当前目标：在截图中找到“$buttonText”按钮，点击后应进入小游戏。")
                appendLine("输入图片尺寸：${imageWidth}x${imageHeight}。")
                appendLine("这是第 $attempt/$maxAttempts 次尝试。")
                appendLine("如果没有看到“$buttonText”，也可以寻找“进入游戏”“开始游戏”“立即玩”等等价按钮。")
            }

            val messages = listOf<ChatMessage>(
                SystemMessage.from(SYSTEM_PROMPT),
                UserMessage.from(
                    ImageContent.from(encodedImage, "image/jpeg"),
                    TextContent(prompt)
                )
            )

            val answer = try {
                val response = CallTracer.trackLlm(
                    model = modelName,
                    hasImageInput = true,
                    messages = messages,
                    iteration = attempt,
                ) {
                    llmClient.chat(messages, emptyList())
                }
                response.text?.trim().orEmpty()
            } catch (e: Exception) {
                Log.e(TAG, "VLM 识别 $buttonText 失败: ${e.message}", e)
                return VisionClickResult(false, "VLM 识别失败: ${e.message}")
            }

            val decision = parseDecision(answer)
            if (decision == null) {
                Log.w(TAG, "VLM 返回无法解析: $answer")
                Thread.sleep(800L)
                continue
            }

            val found = decision.get("found")?.asBooleanSafe() ?: false
            val reason = decision.get("reason")?.asStringSafe().orEmpty()
            if (!found) {
                Log.i(TAG, "第 $attempt 次未找到 $buttonText: $reason")
                Thread.sleep(1000L)
                continue
            }

            val imageX = decision.get("x")?.asDoubleSafe()
            val imageY = decision.get("y")?.asDoubleSafe()
            if (imageX == null || imageY == null) {
                Log.w(TAG, "VLM 找到按钮但未给坐标: $answer")
                continue
            }

            val tapX = (imageX * screenW / imageWidth).roundToInt().coerceIn(0, screenW - 1)
            val tapY = (imageY * screenH / imageHeight).roundToInt().coerceIn(0, screenH - 1)
            val gestureOk = service.performTap(tapX, tapY, 150L)
            val shellOk = if (!gestureOk) service.shellTap(tapX, tapY) else false
            val ok = gestureOk || shellOk
            Log.i(TAG, "点击 $buttonText 坐标 image=($imageX,$imageY) screen=($tapX,$tapY) ok=$ok reason=$reason")
            if (ok) {
                return VisionClickResult(
                    true,
                    "已点击 $buttonText",
                    mapOf("x" to tapX, "y" to tapY, "reason" to reason, "attempt" to attempt)
                )
            }
        }
        val fallback = clickFirstMiniGameCardFallback(service)
        if (fallback.success) {
            return fallback
        }
        return VisionClickResult(false, "多次截图识别仍未点击成功；${fallback.message}")
    }

    private fun clickFirstMiniGameCardFallback(service: ClawAccessibilityService): VisionClickResult {
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        val tapX = (screenW * 0.18f).roundToInt().coerceIn(0, screenW - 1)
        val tapY = (screenH * 0.34f).roundToInt().coerceIn(0, screenH - 1)
        val gestureOk = service.performTap(tapX, tapY, 150L)
        val shellOk = if (!gestureOk) service.shellTap(tapX, tapY) else false
        val ok = gestureOk || shellOk
        Log.i(TAG, "fallback click first mini-game card screen=($tapX,$tapY) ok=$ok")
        return VisionClickResult(
            ok,
            if (ok) "已兜底点击第一个小游戏卡片" else "兜底点击第一个小游戏卡片失败",
            mapOf("x" to tapX, "y" to tapY, "fallback" to "first_mini_game_card")
        )
    }


    private fun step(name: String, success: Boolean, message: String, extra: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "name" to name,
            "success" to success,
            "message" to message,
        ).apply { putAll(extra) }

    private fun parseDecision(answer: String): JsonObject? {
        val jsonText = extractJsonObject(answer) ?: return null
        return try {
            JsonParser.parseString(jsonText).asJsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return text.substring(start, end + 1)
    }

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun JsonElement.asBooleanSafe(): Boolean? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isBoolean -> asBoolean
            isJsonPrimitive -> asString.equals("true", ignoreCase = true)
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun JsonElement.asDoubleSafe(): Double? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isNumber -> asDouble
            isJsonPrimitive -> asString.toDoubleOrNull()
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun JsonElement.asStringSafe(): String? = try {
        if (isJsonPrimitive) asString else GSON.toJson(this)
    } catch (_: Exception) {
        null
    }
}
