package com.apk.claw.android.apps.douyin.tools

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.apk.claw.android.appViewModel
import com.apk.claw.android.agent.llm.LlmClientFactory
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import dev.langchain4j.data.message.ImageContent
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.TextContent
import dev.langchain4j.data.message.UserMessage
import java.io.ByteArrayOutputStream
import java.util.Random

/**
 * 信息流浏览工具（browse_feed）。
 *
 * 持续向上滑动刷视频，用视觉模型判断每帧是否满足给定的多个条件之一。
 * 找到第一个匹配项后停止，并返回匹配的条件以及一个随机概率，供外层 LLM 决定后续操作。
 */
class BrowseFeedTool : BaseTool() {

    companion object {
        private const val TAG = "BrowseFeed"

        private const val SYSTEM_PROMPT =
            "你是一个内容分类器。我会给你一组条件（最多5个）和当前的屏幕内容。\n" +
            "请判断屏幕内容最符合哪一个条件。\n" +
            "规则：\n" +
            "1. 如果符合某个条件，输出该条件的序号（1, 2, 3, 4 或 5）。\n" +
            "2. 如果没有任何条件符合，输出 0。\n" +
            "3. 只输出单个数字，不要任何解释、标点或空格。\n\n" +
            "示例，以下只是示例，最终判断的时候，需要根据屏幕图片和屏幕文字综合做判断：\n" +
            "输入：条件 [1.美食内容（仅视频，排除直播）, 2.健身健身] 屏幕内容：@美食博主 今天做红烧肉\n输出：1\n" +
            "输入：条件 [1.舞蹈视频, 2.招聘相关（视频或广告，排除直播）] 屏幕内容：@程序员 某大厂急招Java开发\n输出：2\n" +
            "输入：条件 [1.宠物内容（仅视频）, 2.汽车资讯] 屏幕内容：@健身教练 深蹲100个\n输出：0"

        private const val DEFAULT_MAX_SCROLLS          = 30
        private const val DEFAULT_SWIPE_DURATION_MS    = 150L
        private const val DEFAULT_WAIT_AFTER_SWIPE_MS  = 300L
        private const val SCREENSHOT_MAX_WIDTH         = 480
        private const val SCREENSHOT_JPEG_QUALITY      = 80
        private const val SUMMARY_MAX_CHARS            = 120
    }

    override fun getName() = "dy_browse_feed"

    override fun getDisplayName() = "抖音-浏览信息流"

    override fun getDescriptionEN() =
        "Continuously scrolls through Douyin's feed to find content matching one of the provided conditions. " +
        "Stops at the first match and returns the matched condition."

    override fun getDescriptionCN() =
        "持续向上滑动抖音视频流，寻找符合给定条件之一的内容。\n" +
        "找到第一个匹配项后立即停止，返回匹配的条件索引。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "conditions", "object",
            "判断条件列表（List<String>），描述希望看到的内容，最多支持 5 个条件。例如：[\"美食\", \"舞蹈\"]",
            true
        ),
        ToolParameter(
            "max_scrolls", "integer",
            "最大滑动次数上限，默认 $DEFAULT_MAX_SCROLLS，超过则停止",
            false
        ),
        ToolParameter(
            "swipe_duration_ms", "integer",
            "每次滑动的持续时间（毫秒），默认 $DEFAULT_SWIPE_DURATION_MS",
            false
        ),
        ToolParameter(
            "skip_current", "boolean",
            "是否跳过当前已显示的视频。若当前视频已处理完需继续向下寻找，请设为 true。",
            false
        ),
        ToolParameter(
            "keywords", "object",
            "屏幕文字关键词白名单（List<String>），默认为空（不过滤）。" +
            "非空时，屏幕 summary 必须包含其中至少一个关键词，才会进入视觉模型判断；否则直接跳过该视频。" +
            "⚠️ 仅在用户明确给出具体关键词时使用，避免误用导致大量内容被错误过滤。",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val conditionsRaw = params["conditions"]
        val conditions = when (conditionsRaw) {
            is List<*> -> conditionsRaw.mapNotNull { it?.toString() }
            is String -> listOf(conditionsRaw)
            else -> return ToolResult.error("参数 conditions 必须是字符串列表")
        }

        if (conditions.isEmpty() || conditions.size > 5) {
            return ToolResult.error("conditions 列表长度必须在 1 到 5 之间")
        }

        val maxScrolls = (params["max_scrolls"] as? Number)?.toInt()
                         ?.coerceAtLeast(1) ?: DEFAULT_MAX_SCROLLS
        val swipeDuration = (params["swipe_duration_ms"] as? Number)?.toLong()
                            ?.coerceIn(100L, 2000L) ?: DEFAULT_SWIPE_DURATION_MS
        val skipCurrent = when (val v = params["skip_current"]) {
            is Boolean -> v
            is String -> v.toBoolean()
            else -> false
        }
        val keywords: List<String> = when (val kw = params["keywords"]) {
            is List<*> -> kw.mapNotNull { it?.toString().takeIf { s -> s?.isNotBlank() == true } }
            is String  -> if (kw.isNotBlank()) listOf(kw) else emptyList()
            else       -> emptyList()
        }

        val service = ClawAccessibilityService.getInstance()
                      ?: return ToolResult.error("无障碍服务未运行")

        // ── Step 0: 前置校验 ──
        val plugin = com.apk.claw.android.apps.douyin.DouyinPlugin
        val detector = plugin.getPageDetector()
        val currentPageStr = detector.detect(service)
        val currentPage = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }

        val isAlreadyInVideoFeed = currentPage in listOf(
            DouyinPageDetector.PageType.FEED_VIDEO,
            DouyinPageDetector.PageType.FEED_AD,
            DouyinPageDetector.PageType.FEED_LIVE_PREVIEW,
            DouyinPageDetector.PageType.SEARCH_VIDEO
        )

        if (!isAlreadyInVideoFeed) {
            if (currentPage == DouyinPageDetector.PageType.SEARCH_RESULTS) {
                Log.i(TAG, "[PreCheck] 当前在搜索结果页，随机点击一个视频进入播放流")
                // 直接从 A11Y 树找屏幕中央可点击节点（搜索结果列表条目），随机点击一个
                val root = service.getRootWithPrefetch()
                val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
                val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
                val screenRect = root?.let { service.getScreenRect(it) }
                    ?: android.graphics.Rect(0, 0, screenW, screenH)
                val candidates = mutableListOf<Pair<Int, Int>>()
                if (root != null) {
                    service.traverseScreenDFS(root, screenRect, 200) { node, bounds, _ ->
                        // 搜索结果条目：可点击、宽度 > 60% 屏宽、位于屏幕中部
                        if (node.isClickable
                            && bounds.width() > screenW * 0.6
                            && bounds.height() in (80..600)
                            && bounds.centerY() > screenH * 0.15
                            && bounds.centerY() < screenH * 0.85) {
                            candidates.add(Pair(bounds.centerX(), bounds.centerY()))
                        }
                        true
                    }
                    try { root.recycle() } catch (_: Exception) {}
                }
                val target = candidates.randomOrNull()
                if (target != null) {
                    service.performTap(target.first, target.second)
                    Thread.sleep(1500)
                } else {
                    return ToolResult.error("搜索结果页未找到可点击的视频条目")
                }
            } else {
                Log.i(TAG, "[PreCheck] 当前页面 ${currentPage.displayName} 非视频流，尝试进入推荐流")
                val navResult = NavigateToTool().execute(mapOf("target" to "feed"))
                if (!navResult.isSuccess) return ToolResult.error("无法进入视频流：${navResult.error}")
            }
        }

        // 如果要求跳过当前视频，先执行一次滑动
        if (skipCurrent) {
            Log.i(TAG, "[PreCheck] skip_current=true, 先执行一次向上滑动")
            val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
            val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
            service.performSwipe(screenW / 2, screenH * 4 / 5, screenW / 2, screenH / 5, swipeDuration)
            Thread.sleep(DEFAULT_WAIT_AFTER_SWIPE_MS)
        }

        val skillConfig = appViewModel.getSkillAgentConfig()
        val llmClient   = LlmClientFactory.create(skillConfig)
        val rng         = Random()

        Log.i(TAG, "▶ START conditions=$conditions maxScrolls=$maxScrolls model=${skillConfig.modelName}")

        var scrollCount = 0
        var matchedIndex = 0
        val historyList = mutableListOf<Map<String, Any?>>()

        while (scrollCount <= maxScrolls) {
            val iterStart = System.currentTimeMillis()
            
            // ── Step 1: 准备阶段 (截图 + 页面识别 + 文本摘要) ──
            val prepStart = System.currentTimeMillis()
            val currentPageStr = detector.detect(service)
            val pageType = try { 
                DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
            } catch(e: Exception) { 
                DouyinPageDetector.PageType.UNKNOWN 
            }
            val summary  = service.getScreenSummary() ?: ""
            val bitmap   = service.takeScreenshot(2000L, SCREENSHOT_MAX_WIDTH)
            val prepElapsed = System.currentTimeMillis() - prepStart

            if (bitmap == null) {
                return ToolResult.error("无法获取屏幕截图")
            }

            val currentSummary = summary.take(SUMMARY_MAX_CHARS).replace("\n", " ")
            historyList.add(mapOf(
                "slide"     to scrollCount,
                "page_type" to pageType.name,
                "summary"   to currentSummary,
            ))

            // ── 关键词预过滤（keywords 非空时）────────────────────────────────
            if (keywords.isNotEmpty()) {
                val hit = keywords.any { kw -> currentSummary.contains(kw, ignoreCase = true) }
                if (!hit) {
                    Log.i(TAG, "scroll=$scrollCount keywords 未命中，跳过 VLM 直接滑动")
                    CallTracer.recordSub("browse_feed.iter", iterStart, mapOf(
                        "scroll_idx"     to scrollCount,
                        "page_type"      to pageType.name,
                        "keywords_hit"   to false,
                        "action"         to "skip",
                        "current_summary" to currentSummary,
                    ))
                    if (scrollCount >= maxScrolls) break
                    val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
                    val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
                    service.performSwipe(screenW / 2, screenH * 4 / 5, screenW / 2, screenH / 5, swipeDuration)
                    scrollCount++
                    Thread.sleep(DEFAULT_WAIT_AFTER_SWIPE_MS)
                    continue
                }
                Log.i(TAG, "scroll=$scrollCount keywords 命中（${keywords.find { currentSummary.contains(it, ignoreCase = true) }}），进入 VLM 判断")
            }

            val questionText = buildString {
                appendLine("【当前抖音页面状态】")
                appendLine("页面名称：${pageType.displayName}")
                appendLine()
                if (summary.isNotEmpty() && summary != "(无法获取屏幕内容)") {
                    appendLine("【屏幕文字内容】")
                    appendLine(summary.take(SUMMARY_MAX_CHARS))
                    appendLine()
                }
                appendLine("【判断规则】")
                appendLine("- 核心原则：【当前抖音页面状态】是由程序通过底层特征 ID 识别的，**绝对准确**。请无视图片中可能存在的干扰，以此状态为准。")
                appendLine("- 类型判定示例：")
                appendLine("    * 只要页面名称是「推荐流-广告」，它就是「广告」，即便画面看起来像普通视频。")
                appendLine("    * 只要页面名称是「推荐流-直播预览」或「直播流-直播间」，它就是「直播」，即便画面是静态的。")
                appendLine("    * 只要页面名称是「推荐流-视频」或「搜索流-视频」，它就是「视频」。")
                appendLine("- 匹配逻辑：")
                appendLine("    1. 先看条件中的类型约束（如“仅视频”）。如果当前页面状态不符，直接输出 0。")
                appendLine("    2. 如果类型相符，再根据画面判断内容主题是否匹配。")
                appendLine("- 请从下述候选列表中选择一个最符合当前屏幕内容的条件，都不满足返回0：")
                conditions.forEachIndexed { index, s ->
                    appendLine("${index + 1}. $s")
                }
            }

            val userMessage = UserMessage.from(
                ImageContent.from(encodeScreenshot(bitmap), "image/jpeg"),
                TextContent(questionText)
            )

            // ── Step 2: 模型请求阶段（通过 trackLlm 记录 generation-create 事件）──
            val llmStart = System.currentTimeMillis()
            val msgList = listOf(SystemMessage.from(SYSTEM_PROMPT), userMessage)
            val llmResponse = try {
                CallTracer.trackLlm(
                    model         = skillConfig.modelName,
                    hasImageInput = true,
                    messages      = msgList,
                    iteration     = scrollCount,
                ) {
                    llmClient.chat(msgList, emptyList())
                }
            } catch (e: Exception) {
                Log.e(TAG, "LLM call failed at scroll=$scrollCount: ${e.message}")
                null
            }
            val answer = llmResponse?.text?.trim() ?: "0"
            val llmElapsed = System.currentTimeMillis() - llmStart

            val inTokens  = llmResponse?.tokenUsage?.inputTokenCount()  ?: 0
            val outTokens = llmResponse?.tokenUsage?.outputTokenCount() ?: 0
            val iterTotalElapsed = System.currentTimeMillis() - iterStart
            Log.i(TAG, "scroll=$scrollCount pageType=${pageType.name} answer=$answer " +
                    "| [TimeStats] Total:${iterTotalElapsed}ms (Prep:${prepElapsed}ms, LLM:${llmElapsed}ms)" +
                    " | [Tokens] in=$inTokens out=$outTokens")

            matchedIndex = answer.toIntOrNull() ?: 0
            val action = if (matchedIndex in 1..conditions.size) "match" else "scroll"
            CallTracer.recordSub("browse_feed.iter", iterStart, mapOf(
                "scroll_idx"      to scrollCount,
                "page_type"       to pageType.name,
                "keywords_hit"    to (keywords.isEmpty() || keywords.any { currentSummary.contains(it, ignoreCase = true) }),
                "vlm_answer"      to answer,
                "action"          to action,
                "current_summary" to currentSummary,
            ))

            if (matchedIndex in 1..conditions.size) {
                val matchedCondition = conditions[matchedIndex - 1]

                Log.i(TAG, "✅ MATCH! Condition: $matchedCondition, Index: $matchedIndex")

                return ToolResult.success(mapOf(
                    "matched"           to true,
                    "matched_index"     to matchedIndex,
                    "matched_condition" to matchedCondition,
                    "scroll_count"      to scrollCount,
                    "history"           to historyList,
                ))
            }

            // 未匹配，继续滑动
            if (scrollCount >= maxScrolls) break

            val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
            val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
            val cx      = screenW / 2
            service.performSwipe(cx, screenH * 4 / 5, cx, screenH / 5, swipeDuration)
            scrollCount++
            Thread.sleep(DEFAULT_WAIT_AFTER_SWIPE_MS)
        }

        return ToolResult.success(mapOf(
            "matched"      to false,
            "scroll_count" to scrollCount,
            "history"      to historyList,
        ))
    }

    private fun encodeScreenshot(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
