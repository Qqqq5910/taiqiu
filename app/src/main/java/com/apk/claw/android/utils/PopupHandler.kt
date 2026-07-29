package com.apk.claw.android.utils

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.google.gson.Gson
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
 * 通用弹窗处理器。
 *
 * 分两类能力：
 * 1. 无障碍规则：已能从节点快照看到特征节点时，按结构化规则点击目标节点。
 * 2. VLM 坐标：节点规则覆盖不了时，基于截图和追加提示词定位点击坐标。
 */
object PopupHandler {

    private const val TAG = "PopupHandler"
    private const val MAX_STEPS = 3
    private const val SCREENSHOT_MAX_LONG_EDGE = 1024
    private const val SCREENSHOT_JPEG_QUALITY = 88
    private const val COORDINATE_SCALE = 1000.0

    private val GSON = Gson()

    private const val BASE_VLM_SYSTEM_PROMPT = """
# Role
你是一个专业的手机 UI 自动化视觉定位助手。你的任务是精准识别屏幕截图中的弹窗、浮层、广告、权限框、升级提示、协议提示或引导浮层，并返回最适合当前业务继续执行的处理目标中心点相对坐标。注意：目标不一定是“关闭”，也可能是确认、允许、跳过、稍后处理或其它业务规则指定的按钮。

# Task
检查当前截图是否有覆盖主界面的弹窗或浮层。如果有，只选择一个最安全、最适合让当前流程继续执行的处理目标；如果没有弹窗，立即返回 has_popup=false。

通用规则：
- 只处理覆盖主界面、阻挡当前流程继续操作的弹窗或浮层。
- 正常页面内容、导航按钮、列表条目、主流程按钮不是弹窗，不要为了推进流程点击它们。
- 对无法明确判断的弹窗，不要乱点高风险按钮；如果没有明确关闭/取消/允许/确定类目标，返回 has_popup=false。
- 如果业务追加规则与通用规则冲突，以业务追加规则为准。

# Output Rules
1. 坐标格式：必须返回基于 0~1000 的相对中心点坐标 target={"x": number, "y": number}。
2. target 只包含中心点 x/y，不要返回图片像素坐标或真实屏幕像素坐标。
3. 输出限制：不要包含解释或多余文本，仅输出一个合法 JSON 对象。
4. 如果未发现覆盖主流程的弹窗，输出：{"has_popup":false,"target":null,"reason":"未发现弹窗"}。
"""

    data class AccessibilityRule(
        val name: String,
        val triggerKeywords: List<String>,
        val targetKeywords: List<String>,
        val requireAllTriggers: Boolean = true,
        val exactMatch: Boolean = true,
    )

    enum class Method { NONE, ACCESSIBILITY_RULE, VLM_COORDINATE }

    data class Result(
        val handled: Boolean,
        val attemptedSteps: Int,
        val method: Method,
        val status: String,
        val message: String,
    )

    fun handleByAccessibilityRules(
        service: ClawAccessibilityService,
        nodes: List<Map<String, Any>>,
        rules: List<AccessibilityRule>,
        logTag: String = TAG,
        logContext: String = "无障碍弹窗规则",
    ): Result {
        for (rule in rules) {
            if (!matchesRule(nodes, rule)) continue
            val targetNode = rule.targetKeywords.firstNotNullOfOrNull { keyword ->
                findNode(nodes, keyword, rule.exactMatch)
            }
            if (targetNode == null) {
                Log.w(logTag, "[$logContext] 检测到弹窗规则 '${rule.name}'，但未找到目标节点: ${rule.targetKeywords}")
                return Result(false, 0, Method.ACCESSIBILITY_RULE, "target_not_found", "检测到 '${rule.name}'，但未找到目标节点")
            }
            val clicked = clickNodeCenter(service, targetNode, logTag, "[$logContext] ${rule.name}")
            return Result(
                handled = clicked,
                attemptedSteps = 1,
                method = Method.ACCESSIBILITY_RULE,
                status = if (clicked) "popup_handled" else "tap_failed",
                message = if (clicked) "已处理弹窗: ${rule.name}" else "点击弹窗目标失败: ${rule.name}",
            )
        }
        return Result(false, 0, Method.NONE, "no_rule_matched", "未命中无障碍弹窗规则")
    }

    fun handleByVlm(
        service: ClawAccessibilityService,
        promptRules: List<String>,
        logTag: String = TAG,
        logContext: String = "VLM弹窗处理",
        maxSteps: Int = MAX_STEPS,
    ): Result {
        val stepLimit = maxSteps.coerceIn(1, MAX_STEPS)
        val skillConfig = appViewModel.getSkillAgentConfig().copy(maxIterations = stepLimit)
        val llmClient = LlmClientFactory.create(skillConfig)
        var clickedCount = 0

        for (step in 1..stepLimit) {
            val rawScreenW = service.getScreenWidth().takeIf { it > 0 }
            val rawScreenH = service.getScreenHeight().takeIf { it > 0 }
            val targetWidth = ScreenshotScaleUtils.targetWidthForMaxLongEdge(
                screenWidth = rawScreenW,
                screenHeight = rawScreenH,
                maxLongEdge = SCREENSHOT_MAX_LONG_EDGE,
            )
            val bitmap = service.takeScreenshot(2000L, targetWidth)
                ?: return Result(clickedCount > 0, step - 1, Method.VLM_COORDINATE, "screenshot_failed", "无法获取屏幕截图")

            val imageWidth = bitmap.width
            val imageHeight = bitmap.height
            val screenW = rawScreenW ?: imageWidth
            val screenH = rawScreenH ?: imageHeight
            val prompt = buildStepPrompt(step, stepLimit, logContext, screenW, screenH, imageWidth, imageHeight, promptRules)
            val messages = listOf<ChatMessage>(
                SystemMessage.from(BASE_VLM_SYSTEM_PROMPT),
                UserMessage.from(
                    ImageContent.from(encodeScreenshot(bitmap), "image/jpeg"),
                    TextContent(prompt)
                )
            )

            val answer = try {
                val llmStart = System.currentTimeMillis()
                val response = CallTracer.trackLlm(
                    model = skillConfig.modelName,
                    hasImageInput = true,
                    messages = messages,
                    iteration = step,
                ) {
                    llmClient.chat(messages, emptyList())
                }
                CallTracer.recordSub("popup_handler.vlm", llmStart, mapOf(
                    "context" to logContext,
                    "step" to step,
                    "answer" to (response.text ?: "").take(300),
                ))
                response.text?.trim().orEmpty()
            } catch (e: Exception) {
                Log.e(logTag, "[$logContext] VLM 弹窗判断失败: ${e.message}", e)
                return Result(clickedCount > 0, step - 1, Method.VLM_COORDINATE, "llm_failed", "VLM 弹窗判断失败: ${e.message}")
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }

            val decision = parseDecision(answer)
            if (decision == null) {
                Log.w(logTag, "[$logContext] 弹窗判断返回无法解析: $answer")
                return Result(clickedCount > 0, step, Method.VLM_COORDINATE, "parse_failed", "弹窗判断返回无法解析")
            }

            val hasPopup = decision.get("has_popup")?.asBooleanSafe() ?: false
            if (!hasPopup) {
                val status = if (clickedCount > 0) "popup_dismissed" else "no_popup"
                val message = decision.get("reason")?.asStringSafe() ?: "未发现弹窗"
                Log.i(logTag, "[$logContext] 第 $step 轮未发现需处理弹窗: status=$status, clicked=$clickedCount, reason=$message")
                return Result(clickedCount > 0, step, Method.VLM_COORDINATE, status, message)
            }

            val relativePoint = parseRelativePoint(decision)
            if (relativePoint == null) {
                Log.w(logTag, "[$logContext] 识别到弹窗但未返回可点击相对坐标: answer=$answer")
                return Result(clickedCount > 0, step, Method.VLM_COORDINATE, "missing_coordinate", "识别到弹窗但未返回可点击相对坐标")
            }

            val rawX = relativePoint.first.coerceIn(0.0, COORDINATE_SCALE)
            val rawY = relativePoint.second.coerceIn(0.0, COORDINATE_SCALE)
            val imageX = rawX * imageWidth / COORDINATE_SCALE
            val imageY = rawY * imageHeight / COORDINATE_SCALE
            val tapX = (rawX * screenW / COORDINATE_SCALE).roundToInt().coerceIn(0, screenW - 1)
            val tapY = (rawY * screenH / COORDINATE_SCALE).roundToInt().coerceIn(0, screenH - 1)
            val reason = decision.get("reason")?.asStringSafe().orEmpty()
            val targetType = decision.get("target_type")?.asStringSafe().orEmpty()
            Log.i(logTag, "[$logContext] 第 $step 轮点击弹窗坐标: raw1000=($rawX,$rawY), image=($imageX,$imageY), screen=($tapX,$tapY), targetType=$targetType, reason=$reason")

            if (!service.performTap(tapX, tapY)) {
                Log.w(logTag, "[$logContext] 点击弹窗坐标失败: screen=($tapX,$tapY), reason=$reason")
                return Result(clickedCount > 0, step, Method.VLM_COORDINATE, "tap_failed", "点击弹窗坐标失败")
            }
            clickedCount++
            Thread.sleep(1000L)
        }

        val finalStatus = if (clickedCount > 0) "popup_dismissed_max_steps" else "no_popup_max_steps"
        Log.i(logTag, "[$logContext] 弹窗处理达到步数上限: status=$finalStatus, clicked=$clickedCount, steps=$stepLimit")
        return Result(clickedCount > 0, stepLimit, Method.VLM_COORDINATE, finalStatus, "弹窗处理已执行 $stepLimit 轮")
    }

    private fun matchesRule(nodes: List<Map<String, Any>>, rule: AccessibilityRule): Boolean {
        if (rule.triggerKeywords.isEmpty()) return false
        return if (rule.requireAllTriggers) {
            rule.triggerKeywords.all { keyword -> findNode(nodes, keyword, rule.exactMatch) != null }
        } else {
            rule.triggerKeywords.any { keyword -> findNode(nodes, keyword, rule.exactMatch) != null }
        }
    }

    private fun findNode(nodes: List<Map<String, Any>>, keyword: String, exactMatch: Boolean): Map<String, Any>? {
        return nodes.firstOrNull { node ->
            val text = (node["text"] as? String) ?: ""
            val desc = (node["desc"] as? String) ?: ""
            if (exactMatch) text == keyword || desc == keyword else text.contains(keyword) || desc.contains(keyword)
        }
    }

    private fun clickNodeCenter(service: ClawAccessibilityService, node: Map<String, Any>, logTag: String, label: String): Boolean {
        val c = node["c"] as? List<*> ?: return false
        if (c.size != 2) return false
        val cx = (c[0] as Number).toInt()
        val cy = (c[1] as Number).toInt()
        val ok = service.performTap(cx, cy)
        Log.i(logTag, "$label 点击节点中心: ($cx,$cy), ok=$ok")
        return ok
    }

    private fun buildStepPrompt(
        step: Int,
        stepLimit: Int,
        logContext: String,
        screenW: Int,
        screenH: Int,
        imageWidth: Int,
        imageHeight: Int,
        promptRules: List<String>,
    ): String {
        return buildString {
            appendLine("这是第 $step/$stepLimit 轮弹窗处理。调用场景：$logContext。")
            appendLine("当前设备真实屏幕尺寸：${screenW}x${screenH}。")
            appendLine("输入图片尺寸：${imageWidth}x${imageHeight}，截图可能经过等比例缩放，请保持对 UI 元素比例的感知。")
            appendLine("你只负责处理正常流程中不应出现、且正在遮挡主界面的弹窗或浮层。")
            if (promptRules.isNotEmpty()) {
                appendLine("业务追加规则：")
                promptRules.forEach { appendLine("- $it") }
            }
            appendLine("如果当前截图没有遮挡主流程的弹窗或浮层，返回 has_popup=false。")
            appendLine("如果有弹窗，请返回 0~1000 相对中心点坐标 target={\"x\":number,\"y\":number}。")
        }
    }

    private fun parseRelativePoint(decision: JsonObject): Pair<Double, Double>? {
        val target = decision.get("target")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val x = target.get("x")?.asDoubleSafe()
        val y = target.get("y")?.asDoubleSafe()
        return if (x != null && y != null) x to y else null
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

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun com.google.gson.JsonElement.asBooleanSafe(): Boolean? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isBoolean -> asBoolean
            isJsonPrimitive -> asString.equals("true", ignoreCase = true)
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun com.google.gson.JsonElement.asDoubleSafe(): Double? = try {
        when {
            isJsonPrimitive && asJsonPrimitive.isNumber -> asDouble
            isJsonPrimitive -> asString.toDoubleOrNull()
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    private fun com.google.gson.JsonElement.asStringSafe(): String? = try {
        if (isJsonPrimitive) asString else GSON.toJson(this)
    } catch (_: Exception) {
        null
    }
}
