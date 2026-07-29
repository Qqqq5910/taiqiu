package com.apk.claw.android.apps.douyin.utils

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.util.Log

/**
 * 语音聊天室 2×4 麦位的像素级占用检测。
 *
 * 由于直播间背景皮肤包含渐变/粒子效果，不同位置的空麦位像素差异可能很大，
 * 因此采用"每位置独立模板"策略：开播时为 8 个位置各存一份空位快照。
 *
 * 模板来源：
 *   - 主播端：开播时 8 个麦位全空，captureAllTemplates 一次采集全部
 *   - 观众端：自比较聚类，同行内相似的归为空位簇，逐位置缓存
 */
object MicSeatPixelAnalyzer {

    private const val TAG = "MicSeatPixel"

    /**
     * MSE 阈值：低于此值判定为空位。
     * 实测数据（每位置独立模板）：
     *   - 空位（静态背景区域）MSE < 50
     *   - 空位（有动画叠加的区域，如鲸鱼尾巴经过）MSE ~700-1200
     *   - 有人上麦（头像+昵称 vs 空位占位图）MSE > 2000
     */
    const val EMPTY_MSE_THRESHOLD = 1500.0

    @Volatile
    private var perSlotTemplates: List<IntArray>? = null
    private var templateW: Int = 0
    private var templateH: Int = 0

    @Volatile
    private var cachedTemplate: IntArray? = null

    fun hasTemplate(): Boolean = perSlotTemplates != null || cachedTemplate != null

    fun hasPerSlotTemplates(): Boolean = perSlotTemplates != null

    fun clearTemplate() {
        perSlotTemplates = null
        cachedTemplate = null
        templateW = 0
        templateH = 0
        Log.i(TAG, "模板已清除")
    }

    /**
     * 从 Bitmap 中裁出指定 Rect 区域的像素数组。
     * Rect 会与 bitmap bounds 做 intersect 防止越界；intersect 为空则返回 null。
     */
    fun extractSlotPixels(bitmap: Bitmap, slotRect: Rect): IntArray? {
        val bitmapBounds = Rect(0, 0, bitmap.width, bitmap.height)
        val clipped = Rect(slotRect)
        if (!clipped.intersect(bitmapBounds)) {
            Log.w(TAG, "Rect $slotRect 与 bitmap($bitmapBounds) 无交集")
            return null
        }
        val w = clipped.width()
        val h = clipped.height()
        if (w <= 0 || h <= 0) return null

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, clipped.left, clipped.top, w, h)
        return pixels
    }

    /**
     * 主播端：开播时 8 位全空，为每个位置各采一份模板。
     * @return 成功采集的模板数量
     */
    fun captureAllTemplates(bitmap: Bitmap, slots: List<Rect>): Int {
        val templates = ArrayList<IntArray>(slots.size)
        for (slot in slots) {
            val pixels = extractSlotPixels(bitmap, slot)
            if (pixels == null) {
                Log.w(TAG, "captureAllTemplates: slot=$slot 裁剪失败，中止")
                return 0
            }
            templates.add(pixels)
        }
        perSlotTemplates = templates
        if (slots.isNotEmpty()) {
            val bitmapBounds = Rect(0, 0, bitmap.width, bitmap.height)
            val clipped = Rect(slots[0])
            clipped.intersect(bitmapBounds)
            templateW = clipped.width()
            templateH = clipped.height()
        }
        Log.i(TAG, "全位置模板采集成功: ${templates.size} 个, 每个 ${templateW}x${templateH}")
        return templates.size
    }

    /**
     * 兼容旧接口：采集单个模板（观众端聚类用）。
     */
    fun captureTemplate(bitmap: Bitmap, slotRect: Rect): Boolean {
        val bitmapBounds = Rect(0, 0, bitmap.width, bitmap.height)
        val clipped = Rect(slotRect)
        if (!clipped.intersect(bitmapBounds)) {
            Log.w(TAG, "captureTemplate: Rect 越界, slot=$slotRect bitmap=$bitmapBounds")
            return false
        }
        val pixels = extractSlotPixels(bitmap, clipped) ?: return false
        cachedTemplate = pixels
        templateW = clipped.width()
        templateH = clipped.height()
        Log.i(TAG, "单模板采集成功: ${templateW}x${templateH}, ${pixels.size} pixels")
        return true
    }

    /**
     * 计算两个等大像素数组的 RGB 均方误差。
     * 公式：sum((r1-r2)^2 + (g1-g2)^2 + (b1-b2)^2) / (3 * N)
     * 长度不等时返回 Double.MAX_VALUE。
     */
    fun computeMSE(pixels1: IntArray, pixels2: IntArray): Double {
        if (pixels1.size != pixels2.size || pixels1.isEmpty()) return Double.MAX_VALUE
        var sum = 0L
        for (i in pixels1.indices) {
            val c1 = pixels1[i]
            val c2 = pixels2[i]
            val dr = Color.red(c1) - Color.red(c2)
            val dg = Color.green(c1) - Color.green(c2)
            val db = Color.blue(c1) - Color.blue(c2)
            sum += (dr * dr + dg * dg + db * db).toLong()
        }
        return sum.toDouble() / (3.0 * pixels1.size)
    }

    /**
     * 用缓存模板逐一比对各格子，判断空位/有人。
     * 优先使用"每位置独立模板"，不存在时用单模板兜底。
     * @return 每个格子的空位状态（true=空位），无模板时返回 null 表示应降级。
     */
    fun classifySlots(bitmap: Bitmap, slots: List<Rect>): List<Boolean>? {
        val perSlot = perSlotTemplates
        if (perSlot != null && perSlot.size == slots.size) {
            return classifyWithPerSlotTemplates(bitmap, slots, perSlot)
        }
        val single = cachedTemplate ?: return null
        return classifyWithSingleTemplate(bitmap, slots, single)
    }

    private fun classifyWithPerSlotTemplates(
        bitmap: Bitmap, slots: List<Rect>, templates: List<IntArray>
    ): List<Boolean> {
        val result = ArrayList<Boolean>(slots.size)
        for (i in slots.indices) {
            val pixels = extractSlotPixels(bitmap, slots[i])
            val template = templates[i]
            if (pixels == null || pixels.size != template.size) {
                result.add(false)
                continue
            }
            val mse = computeMSE(pixels, template)
            val isEmpty = mse < EMPTY_MSE_THRESHOLD
            Log.d(TAG, "slot[${i}]=${slots[i].toShortString()} MSE=%.1f → %s".format(mse, if (isEmpty) "空位" else "有人"))
            result.add(isEmpty)
        }
        return result
    }

    private fun classifyWithSingleTemplate(
        bitmap: Bitmap, slots: List<Rect>, template: IntArray
    ): List<Boolean> {
        val result = ArrayList<Boolean>(slots.size)
        for (i in slots.indices) {
            val pixels = extractSlotPixels(bitmap, slots[i])
            if (pixels == null || pixels.size != template.size) {
                result.add(false)
                continue
            }
            val mse = computeMSE(pixels, template)
            val isEmpty = mse < EMPTY_MSE_THRESHOLD
            Log.d(TAG, "slot[${i}]=${slots[i].toShortString()} MSE=%.1f → %s".format(mse, if (isEmpty) "空位" else "有人"))
            result.add(isEmpty)
        }
        return result
    }

    /**
     * 观众端自比较聚类：两两计算 MSE，找到 2+ 个相似图块作为"空位簇"，
     * 缓存其中一个为单模板，并返回分类结果。
     * @return 每个格子的空位状态（true=空位），无法成簇时返回 null 表示应降级。
     */
    fun clusterAndCache(bitmap: Bitmap, slots: List<Rect>): List<Boolean>? {
        if (slots.size < 2) return null

        val pixelsList = slots.map { extractSlotPixels(bitmap, it) }

        val clusterMembers = mutableSetOf<Int>()
        for (i in pixelsList.indices) {
            val pi = pixelsList[i] ?: continue
            for (j in i + 1 until pixelsList.size) {
                val pj = pixelsList[j] ?: continue
                if (pi.size != pj.size) continue
                val mse = computeMSE(pi, pj)
                if (mse < EMPTY_MSE_THRESHOLD) {
                    clusterMembers.add(i)
                    clusterMembers.add(j)
                }
            }
        }

        if (clusterMembers.size < 2) {
            Log.i(TAG, "自比较未找到空位簇 (相似组大小=${clusterMembers.size})")
            return null
        }

        val templateIdx = clusterMembers.first()
        val templateSlot = slots[templateIdx]
        val bitmapBounds = Rect(0, 0, bitmap.width, bitmap.height)
        val clipped = Rect(templateSlot)
        if (clipped.intersect(bitmapBounds)) {
            cachedTemplate = pixelsList[templateIdx]
            templateW = clipped.width()
            templateH = clipped.height()
            Log.i(TAG, "自比较聚类成功: 空位簇=${clusterMembers.size}个, 模板=${templateW}x${templateH}")
        }

        val result = ArrayList<Boolean>(slots.size)
        for (i in slots.indices) {
            val pi = pixelsList[i]
            if (pi == null) {
                result.add(false)
                continue
            }
            val inCluster = i in clusterMembers
            if (!inCluster && cachedTemplate != null && pi.size == cachedTemplate!!.size) {
                val mse = computeMSE(pi, cachedTemplate!!)
                result.add(mse < EMPTY_MSE_THRESHOLD)
            } else {
                result.add(inCluster)
            }
        }

        Log.i(TAG, "聚类分类结果: 空位=${result.count { it }}, 有人=${result.count { !it }}")
        return result
    }
}
