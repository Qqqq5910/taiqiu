package com.apk.claw.android.core

import android.graphics.Rect
import android.util.Log
import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 无障碍树被系统弹窗遮挡时的 OCR 降级方案。
 *
 * 触发条件：[ClawAccessibilityService.getScreenTree] 或 [ClawAccessibilityService.getScreenSummary]
 * 返回 null（通常是系统权限弹窗、PIN 解锁页面等系统级界面遮挡了目标 App）。
 *
 * 降级流程：
 *  1. 截图（缩放到 720px 宽，减少内存和 OCR 耗时）
 *  2. ML Kit Chinese OCR 识别全屏文字 + bounding box
 *  3. bitmap 坐标 → 屏幕坐标换算
 *  4. 启发式判断是否为系统弹窗（根据 root 包名）
 *  5. 返回结构化 [OcrSnapshot]，供 LLM 做决策（如直接 tap 按钮坐标）
 *
 * 所有方法均为同步阻塞，必须在后台线程调用。
 */
object ScreenOcrFallback {

    private const val TAG = "ScreenOcrFallback"

    /** 截图目标宽度（px）。ML Kit 在 720~1080px 下准确率最佳，同时节省内存。 */
    private const val SCREENSHOT_WIDTH = 720

    /** OCR 截图超时 */
    private const val SCREENSHOT_TIMEOUT_MS = 3000L

    // ── Data classes ──────────────────────────────────────────────────────────

    /**
     * 单条 OCR 文字结果，坐标已换算为屏幕坐标。
     */
    data class OcrTextItem(
        val text: String,
        /** 文字区域中心 X（屏幕像素坐标） */
        val centerX: Int,
        /** 文字区域中心 Y（屏幕像素坐标） */
        val centerY: Int,
        /** 文字区域四角（屏幕像素坐标），格式 "[l,t][r,b]" */
        val bounds: String
    ) {
        fun toMap(): Map<String, Any> = mapOf(
            "text" to text,
            "center_x" to centerX,
            "center_y" to centerY,
            "bounds" to bounds
        )
    }

    /**
     * OCR 降级快照，结构化描述当前屏幕可见内容。
     *
     * @param pageType         `"system_dialog"` 或 `"ocr_fallback"`
     * @param dialogTitle      系统弹窗标题文本（启发式：第一行文字），可能为 null
     * @param texts            所有识别到的文字条目，按 Y 轴从上到下排列
     * @param interactiveHints 启发式识别到的可点击按钮文字（通常在弹窗下半部分）
     */
    data class OcrSnapshot(
        val pageType: String,
        val dialogTitle: String?,
        val texts: List<OcrTextItem>,
        val interactiveHints: List<String>
    ) {
        /**
         * 返回与 [ClawAppManager.getSnapshot] 格式一致的 Map，方便 LLM 统一处理：
         *   ctx         → { app, page }
         *   screen_texts → 所有 OCR 文字用 | 拼接
         *   nodes       → 每条文字对应的交互节点 { text, c:[cx,cy], b:[l,t,r,b] }
         */
        fun toMap(): Map<String, Any> {
            val screenTexts = texts.joinToString("|") { it.text }

            // 把每条 OCR 文字转成和 UniversalPageHandler 一致的 node 格式
            val nodes = texts.map { item ->
                // bounds 格式 "[l,t][r,b]" → 解析出四个数字
                val nums = Regex("\\d+").findAll(item.bounds).map { it.value.toInt() }.toList()
                val map = mutableMapOf<String, Any>(
                    "text" to item.text,
                    "c" to listOf(item.centerX, item.centerY)
                )
                if (nums.size == 4) {
                    map["b"] = listOf(nums[0], nums[1], nums[2], nums[3])
                }
                map
            }

            val result = mutableMapOf<String, Any>(
                "ctx" to mapOf(
                    "app" to "system",
                    "page" to pageType   // "system_dialog" 或 "ocr_fallback"
                ),
                "screen_texts" to screenTexts,
                "nodes" to nodes
            )
            if (dialogTitle != null) {
                result["dialog_title"] = dialogTitle
            }
            if (interactiveHints.isNotEmpty()) {
                result["interactive_hints"] = interactiveHints
            }
            return result
        }
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /** 最近一次成功截图的 bitmap（弱引用缓存，2s 内复用，避免系统连续截图限流）。 */
    private var cachedBitmap: android.graphics.Bitmap? = null
    private var cacheTimestamp: Long = 0L
    private const val CACHE_TTL_MS = 2000L

    /**
     * 构建 OCR 降级快照。
     *
     * 在 [ClawAccessibilityService.getScreenTree] / [getScreenSummary] 返回 null 后调用。
     * 该方法会截图 + OCR，可能耗时 1~4 秒，请确保在后台线程调用。
     *
     * 截图策略：
     * - 如果 2s 内有缓存截图，直接复用（避免系统连续截图限流 error code 3）
     * - 否则重试最多 3 次，每次间隔 400ms
     *
     * @return OCR 快照；截图或 OCR 均失败时返回 null（调用方可继续抛原有错误）
     */
    @JvmStatic
    fun buildOcrSnapshot(service: ClawAccessibilityService): OcrSnapshot? {
        val screenW = service.getScreenWidth()
        val screenH = service.getScreenHeight()

        // ① 截图（带缓存 + 重试）
        val bitmap = takeScreenshotWithRetry(service)
        if (bitmap == null) {
            Log.w(TAG, "takeScreenshot failed after retries, cannot OCR fallback")
            return null
        }

        val bitmapW = bitmap.width
        val bitmapH = bitmap.height
        Log.d(TAG, "screenshot ${bitmapW}x${bitmapH}, screen ${screenW}x${screenH}")

        // ② ML Kit OCR（不 recycle，因为 bitmap 可能是缓存对象）
        val hits = MlKitOcrUtils.recognizeText(bitmap)

        if (hits.isEmpty()) {
            Log.w(TAG, "OCR returned no results")
            return null
        }

        // ③ 坐标换算：bitmap → 屏幕
        val scaleX = if (bitmapW > 0) screenW.toFloat() / bitmapW else 1f
        val scaleY = if (bitmapH > 0) screenH.toFloat() / bitmapH else 1f

        val items = hits
            .sortedBy { it.boundingBox.top }
            .map { hit -> hit.toOcrTextItem(scaleX, scaleY) }

        // ④ 判断页面类型
        val pageType = detectPageType(service)

        // ⑤ 启发式：取靠下半屏的短文字作为可点击按钮候选
        val midY = screenH / 2
        val interactiveHints = items
            .filter { it.centerY > midY && it.text.length <= 40 }
            .map { it.text }

        // ⑥ 弹窗标题 = 第一条文字（通常是问题描述）
        val dialogTitle = items.firstOrNull()?.text

        Log.i(TAG, "OCR fallback: pageType=$pageType items=${items.size} hints=$interactiveHints")
        return OcrSnapshot(
            pageType = pageType,
            dialogTitle = dialogTitle,
            texts = items,
            interactiveHints = interactiveHints
        )
    }

    /**
     * 截图 + 重试。
     * 优先使用 2s 内的缓存 bitmap；否则最多重试 3 次，每次等待 400ms。
     */
    private fun takeScreenshotWithRetry(service: ClawAccessibilityService): android.graphics.Bitmap? {
        val now = System.currentTimeMillis()
        val cached = cachedBitmap
        if (cached != null && !cached.isRecycled && now - cacheTimestamp < CACHE_TTL_MS) {
            Log.d(TAG, "复用缓存截图（距上次 ${now - cacheTimestamp}ms）")
            return cached
        }

        val maxRetries = 3
        for (attempt in 1..maxRetries) {
            val bmp = service.takeScreenshot(SCREENSHOT_TIMEOUT_MS, SCREENSHOT_WIDTH)
            if (bmp != null) {
                // 回收旧缓存
                cachedBitmap?.takeIf { !it.isRecycled && it !== bmp }?.recycle()
                cachedBitmap = bmp
                cacheTimestamp = System.currentTimeMillis()
                Log.d(TAG, "截图成功（attempt=$attempt）")
                return bmp
            }
            Log.w(TAG, "截图失败（attempt=$attempt/$maxRetries），等待 400ms 后重试")
            if (attempt < maxRetries) {
                try { Thread.sleep(400) } catch (_: InterruptedException) {}
            }
        }
        return null
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun MlKitOcrUtils.OcrHit.toOcrTextItem(scaleX: Float, scaleY: Float): OcrTextItem {
        val box: Rect = boundingBox
        val sLeft   = (box.left   * scaleX).toInt()
        val sTop    = (box.top    * scaleY).toInt()
        val sRight  = (box.right  * scaleX).toInt()
        val sBottom = (box.bottom * scaleY).toInt()
        return OcrTextItem(
            text    = text,
            centerX = (sLeft + sRight) / 2,
            centerY = (sTop + sBottom) / 2,
            bounds  = "[$sLeft,$sTop][$sRight,$sBottom]"
        )
    }

    /**
     * 判断当前被遮挡的是系统弹窗还是其他 OCR 降级场景。
     *
     * 通过 getRootInActiveWindow() 的包名判断，比解析 shell 命令更可靠。
     */
    private fun detectPageType(service: ClawAccessibilityService): String {
        return try {
            val root = service.getRootWithPrefetch()
            val pkg = root?.packageName?.toString() ?: ""
            when {
                pkg.contains("permissioncontroller") -> "system_dialog"
                pkg.contains("com.android.systemui")  -> "system_dialog"
                pkg.startsWith("com.google.android.")  -> "system_dialog"
                pkg.startsWith("com.android.")         -> "system_dialog"
                else -> "ocr_fallback"
            }
        } catch (e: Exception) {
            Log.w(TAG, "detectPageType failed: ${e.message}")
            "ocr_fallback"
        }
    }
}
