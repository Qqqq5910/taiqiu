package com.apk.claw.android.apps.game.tools

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.ScreenshotScaleUtils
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
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 视觉调试工具：只识别当前截图里的弹窗关闭相关目标并返回坐标，不执行点击。
 */
class DetectPopupCloseTargetTool : BaseTool() {

    companion object {
        private const val TAG = "PopupTargetTest"
        private const val TOOL_NAME = "game_detect_popup_close_target"
        private const val SCREENSHOT_MAX_LONG_EDGE = 1024
        private const val SCREENSHOT_JPEG_QUALITY = 88
        private const val COORDINATE_SCALE = 1000.0
        private val GSON = Gson()

        private const val SYSTEM_PROMPT = """
你是一个手机截图视觉定位器。任务是只识别当前截图中与“关闭弹窗/广告/浮层”有关的可点击目标，并返回坐标；不要规划其它操作，不要输出 JSON 以外的文本。

你需要识别的目标包括：
- x：X、×、叉号图标、圆形关闭图标、角落关闭按钮。
- close_text：关闭、取消、我知道了、暂不开启、不更新、以后再说等文字关闭按钮。
- skip：跳过、跳过广告。
- checkbox_dont_show_again：今日不再弹出、不再提示、不再显示等复选框或勾选框。

识别规则：
1. 只识别覆盖主界面的弹窗/广告/活动浮层上的关闭相关目标；不要识别普通页面按钮。
2. 如果有“今日不再弹出/不再提示/不再显示”复选框，必须作为一个候选返回，但它不是关闭 X。
3. X/叉号必须定位到图标两条线交叉处或按钮中心，不要点标题、问号、边框、卡片内容区、购买按钮或充值区域。
4. 如果能看到多个关闭相关目标，返回 candidates 数组，按推荐点击顺序排序：未勾选复选框优先，其次真正的 X/关闭/跳过。
5. 坐标必须统一使用 0 到 1000 的相对坐标，基于整张截图左上角为 (0,0)、右下角为 (1000,1000)；不要输出 0~1 小数，也不要输出像素坐标。

只输出一个 JSON 对象，格式：
{
  "hasPopup": true,
  "bestTarget": {
    "type": "x",
    "x": 188,
    "y": 98,
    "confidence": 0.86,
    "reason": "弹窗左上角可见 X 关闭图标，坐标取两条线交叉中心"
  },
  "candidates": [
    {"type": "checkbox_dont_show_again", "x": 280, "y": 278, "confidence": 0.78, "reason": "今日不再弹出复选框"},
    {"type": "x", "x": 188, "y": 98, "confidence": 0.86, "reason": "X 关闭图标"}
  ],
  "reason": "发现覆盖游戏界面的月卡弹窗"
}

如果没有弹窗或找不到关闭相关目标：
{"hasPopup": false, "bestTarget": null, "candidates": [], "reason": "未发现覆盖主界面的弹窗关闭目标"}
"""
    }

    override fun getName(): String = TOOL_NAME

    override fun getDisplayName(): String = "游戏-识别弹窗关闭坐标"

    override fun getDescriptionEN(): String =
        "Debug tool that captures the current screen, asks the VLM to locate popup close-related targets, converts 0-1000 relative coordinates to screen x/y, and returns the result without tapping."

    override fun getDescriptionCN(): String =
        "调试工具：截取当前页面，识别弹窗/广告/浮层上的 X、关闭、跳过、今日不再弹出复选框等目标，将模型返回的 0~1000 相对坐标换算成屏幕 x/y 后返回；不执行点击。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter("target_hint", "string", "可选识别提示，例如：优先识别真正的X关闭按钮 / 优先识别今日不再弹出复选框 / 识别所有关闭相关目标", false),
        ToolParameter("save_screenshot", "boolean", "是否保存当前截图到轨迹目录，默认 false；调试时可设为 true", false),
        ToolParameter("model_name", "string", "可选模型覆盖；为空时使用 App 当前配置的技能模型，例如 gpt-5.5", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行，无法截图")

        val targetHint = optionalString(params, "target_hint", "识别所有关闭弹窗相关目标，并推荐最适合下一次点击的目标")
        val saveScreenshot = optionalBoolean(params, "save_screenshot", false)
        val baseSkillConfig = appViewModel.getSkillAgentConfig()
        val modelName = optionalString(params, "model_name", "")
            .trim()
            .ifEmpty { baseSkillConfig.modelName }

        val rawScreenW = service.getScreenWidth().takeIf { it > 0 }
        val rawScreenH = service.getScreenHeight().takeIf { it > 0 }
        val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
            screenWidth = rawScreenW,
            screenHeight = rawScreenH,
            maxLongEdge = SCREENSHOT_MAX_LONG_EDGE,
        )
        val bitmap = service.takeScreenshot(2500L, targetWidth)
            ?: return ToolResult.error("截图失败，无法识别弹窗关闭目标")

        val imageWidth = bitmap.width
        val imageHeight = bitmap.height
        val screenW = rawScreenW ?: imageWidth
        val screenH = rawScreenH ?: imageHeight
        val screenshotFile = if (saveScreenshot) createScreenshotFile() else null
        val encodedImage: String

        try {
            screenshotFile?.let { saveScreenshot(bitmap, it) }
            encodedImage = encodeScreenshot(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        val userPrompt = buildString {
            appendLine("当前是弹窗关闭目标视觉定位测试，只返回识别结果，不要点击。")
            appendLine("输入截图尺寸：${imageWidth}x${imageHeight}。")
            appendLine("当前屏幕尺寸：${screenW}x${screenH}。")
            appendLine("坐标协议：所有 x/y 必须使用 0~1000 相对坐标，左上角 (0,0)，右下角 (1000,1000)。")
            appendLine("测试提示：$targetHint")
            appendLine("请返回 bestTarget 和 candidates。bestTarget 是你最建议测试点击的目标；如果复选框未勾选，可把复选框作为 bestTarget；如果用户提示优先识别 X，则优先返回真正的 X。")
        }

        val messages = listOf<ChatMessage>(
            SystemMessage.from(SYSTEM_PROMPT),
            UserMessage.from(
                ImageContent.from(encodedImage, "image/jpeg"),
                TextContent(userPrompt)
            )
        )

        val llmClient = LlmClientFactory.create(
            baseSkillConfig.copy(
                modelName = modelName,
                maxIterations = 1,
                temperature = 0.0,
                thinkingEffort = if (modelName.contains("doubao-seed", ignoreCase = true)) "minimal" else baseSkillConfig.thinkingEffort
            )
        )

        val llmStart = System.currentTimeMillis()
        val answer = try {
            val response = CallTracer.trackLlm(
                model = modelName,
                hasImageInput = true,
                messages = messages,
                iteration = 1,
            ) {
                llmClient.chat(messages, emptyList())
            }
            response.text?.trim().orEmpty()
        } catch (e: Exception) {
            Log.e(TAG, "VLM 识别弹窗关闭目标失败: ${e.message}", e)
            return ToolResult.error("VLM 识别弹窗关闭目标失败: ${e.message}")
        }
        val llmLatencyMs = System.currentTimeMillis() - llmStart

        val decision = parseDecision(answer)
            ?: return ToolResult.error("VLM 返回无法解析为 JSON: ${answer.take(500)}")

        val bestTarget = decision.getAsJsonObjectSafe("bestTarget")
        val candidates = decision.getAsJsonArray("candidates")
            ?.mapNotNull { it.takeIf { element -> element.isJsonObject }?.asJsonObject }
            .orEmpty()

        val convertedBest = bestTarget?.let { convertTarget(it, screenW, screenH) }
        val convertedCandidates = candidates.map { convertTarget(it, screenW, screenH) }
        val hasPopup = decision.get("hasPopup")?.asBooleanSafe()
            ?: decision.get("has_popup")?.asBooleanSafe()
            ?: convertedCandidates.isNotEmpty()

        return ToolResult.success(mapOf(
            "status" to "ok",
            "tool" to TOOL_NAME,
            "model" to modelName,
            "has_popup" to hasPopup,
            "best_target" to convertedBest,
            "candidates" to convertedCandidates,
            "reason" to (decision.get("reason")?.asStringSafe() ?: ""),
            "raw_answer" to answer,
            "image_size" to mapOf("width" to imageWidth, "height" to imageHeight),
            "screen_size" to mapOf("width" to screenW, "height" to screenH),
            "coordinate_rule" to "raw x/y are 0~1000 relative coordinates; screen_x/screen_y are converted screen coordinates",
            "screenshot" to screenshotFile?.absolutePath,
            "llm_latency_ms" to llmLatencyMs,
        ))
    }

    private fun convertTarget(target: JsonObject, screenW: Int, screenH: Int): Map<String, Any?> {
        val rawX = target.get("x")?.asDoubleSafe()
        val rawY = target.get("y")?.asDoubleSafe()
        val screenX = toScreenCoordinate(rawX, screenW)
        val screenY = toScreenCoordinate(rawY, screenH)
        return mapOf(
            "type" to (target.get("type")?.asStringSafe() ?: "unknown"),
            "raw_x" to rawX,
            "raw_y" to rawY,
            "screen_x" to screenX,
            "screen_y" to screenY,
            "confidence" to target.get("confidence")?.asDoubleSafe(),
            "reason" to (target.get("reason")?.asStringSafe() ?: ""),
        )
    }

    private fun toScreenCoordinate(value: Double?, screenSize: Int): Int? {
        if (value == null || value.isNaN() || value.isInfinite()) return null
        val normalized1000 = value.coerceIn(0.0, 1000.0)
        return (normalized1000 * screenSize / COORDINATE_SCALE).roundToInt().coerceIn(0, screenSize - 1)
    }

    private fun createScreenshotFile(): File {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val baseDir = File(ClawApplication.instance.getExternalFilesDir(null), "game_play/popup_target_test")
        baseDir.mkdirs()
        return File(baseDir, "popup_target_$timestamp.jpg")
    }

    private fun saveScreenshot(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        }
    }

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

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

    private fun optionalBoolean(params: Map<String, Any>, key: String, defaultValue: Boolean): Boolean {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> value.toString().equals("true", ignoreCase = true)
        }
    }

    private fun JsonObject.getAsJsonObjectSafe(memberName: String): JsonObject? = try {
        get(memberName)?.takeIf { it.isJsonObject }?.asJsonObject
    } catch (_: Exception) {
        null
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
