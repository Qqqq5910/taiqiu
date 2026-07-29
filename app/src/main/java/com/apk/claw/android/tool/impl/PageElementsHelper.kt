package com.apk.claw.android.tool.impl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.Base64
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.service.ClawAccessibilityService
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 页面元素标注工具。
 *
 * 功能：
 *  1. 截取 1080p 截图（宽度固定 1080，等比高）
 *  2. 遍历无障碍树收集所有 clickable=true 的节点，过滤掉被父节点完全覆盖的子节点
 *  3. 在 Bitmap 上用彩色方框 + 编号标注每个元素
 *  4. 将标注图（PNG）和元素文字表（TXT）写入 App 外部目录
 *
 * 输出目录：/sdcard/Android/data/com.apk.claw.android/files/page_elements/
 *
 * 使用方式：
 *   val result = PageElementsHelper.capture(service)
 *   result.imagePath  // 标注图路径
 *   result.textMap    // 编号 → 元素描述的文字对照表
 *   result.elements   // 结构化元素列表（供 tap 操作使用）
 */
object PageElementsHelper {

    private const val TAG = "PageElementsHelper"
    private const val TARGET_WIDTH = 720           // 720p 宽度
    private const val SCREENSHOT_TIMEOUT_MS = 5000L
    private const val LLM_JPEG_QUALITY = 75        // 发给 LLM 的 JPEG 质量（PNG 体积约为 JPEG 的 3-5 倍）

    // 标注框颜色循环
    private val PALETTE = intArrayOf(
        Color.parseColor("#FF3B30"),   // 红
        Color.parseColor("#FF9500"),   // 橙
        Color.parseColor("#34C759"),   // 绿
        Color.parseColor("#007AFF"),   // 蓝
        Color.parseColor("#AF52DE"),   // 紫
        Color.parseColor("#FF2D55"),   // 粉
        Color.parseColor("#5AC8FA"),   // 天蓝
        Color.parseColor("#FFCC00"),   // 黄
    )

    // ── 数据结构 ──────────────────────────────────────────────────────────────

    data class Element(
        val idx: Int,
        val label: String,        // 可读标签（text / content-desc / resource-id 短尾）
        val bounds: Rect,         // 屏幕坐标（相对原始分辨率）
        val cx: Int = bounds.centerX(),
        val cy: Int = bounds.centerY(),
    )

    data class CaptureResult(
        val imagePath: String,    // 标注图文件路径
        val textMap: String,      // 编号对照表（多行文本，直接给 LLM）
        val elements: List<Element>,
        val imageBase64: String,  // 标注图 PNG base64，供多模态 LLM 直接查看
    )

    // ── 主函数 ────────────────────────────────────────────────────────────────

    fun capture(service: ClawAccessibilityService): CaptureResult? {
        // 1. 截图（1080p）
        val bitmap = service.takeScreenshot(SCREENSHOT_TIMEOUT_MS, TARGET_WIDTH)
            ?: return null.also { Log.e(TAG, "截图失败") }

        val scaleX = bitmap.width.toFloat() / service.getScreenWidth().coerceAtLeast(1)
        val scaleY = bitmap.height.toFloat() / service.getScreenHeight().coerceAtLeast(1)

        // 2. 收集 clickable 节点
        val rawElements = collectClickable(service, scaleX, scaleY)
        Log.i(TAG, "原始可点击元素: ${rawElements.size} 个")

        // 3. 去重：移除被更小的同类节点完全包含的父节点（保留最细粒度）
        val elements = dedup(rawElements)
        Log.i(TAG, "去重后元素: ${elements.size} 个")

        // 4. 在 Bitmap 上绘制标注
        val annotated = drawAnnotations(bitmap, elements)

        // 5. 写文件
        val dir = File(ClawApplication.instance.getExternalFilesDir(null), "page_elements")
        dir.mkdirs()
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())

        // 本地文件：PNG 无损保存，便于人工核查
        val imgFile = File(dir, "annotated_$ts.png")
        ByteArrayOutputStream().use { baos ->
            annotated.compress(Bitmap.CompressFormat.PNG, 95, baos)
            FileOutputStream(imgFile).use { it.write(baos.toByteArray()) }
        }

        // 发给 LLM 的 base64：JPEG 压缩，体积约为 PNG 的 1/4
        val imageBase64: String
        ByteArrayOutputStream().use { baos ->
            annotated.compress(Bitmap.CompressFormat.JPEG, LLM_JPEG_QUALITY, baos)
            imageBase64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            val sizeKb = baos.size() / 1024
            Log.i(TAG, "LLM image size: ${sizeKb}KB (JPEG q=$LLM_JPEG_QUALITY)")
        }
        annotated.recycle()

        val txtFile = File(dir, "elements_$ts.txt")
        val textMap = buildTextMap(elements)
        txtFile.writeText(textMap, Charsets.UTF_8)

        Log.i(TAG, "已写入: ${imgFile.absolutePath}")
        Log.i(TAG, "已写入: ${txtFile.absolutePath}")

        return CaptureResult(
            imagePath   = imgFile.absolutePath,
            textMap     = textMap,
            elements    = elements,
            imageBase64 = imageBase64,
        )
    }

    // ── 收集 clickable 节点 ───────────────────────────────────────────────────

    private fun collectClickable(
        service: ClawAccessibilityService,
        scaleX: Float,
        scaleY: Float,
    ): List<Element> {
        val root = service.getRootInActiveWindow() ?: return emptyList()
        val result = mutableListOf<Element>()
        var idx = 1
        collectRecursive(root, result, idx, scaleX, scaleY)
        // idx 由递归填充，重新按序排
        return result
    }

    private fun collectRecursive(
        node: AccessibilityNodeInfo?,
        result: MutableList<Element>,
        startIdx: Int,
        scaleX: Float,
        scaleY: Float,
    ) {
        node ?: return
        var idx = startIdx

        // 使用栈迭代（避免深递归 StackOverflow）
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(node)

        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()

            if (cur.isClickable && cur.isVisibleToUser) {
                val rawBounds = Rect()
                cur.getBoundsInScreen(rawBounds)
                if (rawBounds.width() > 0 && rawBounds.height() > 0) {
                    val scaledBounds = Rect(
                        (rawBounds.left   * scaleX).toInt(),
                        (rawBounds.top    * scaleY).toInt(),
                        (rawBounds.right  * scaleX).toInt(),
                        (rawBounds.bottom * scaleY).toInt(),
                    )
                    val label = resolveLabel(cur)
                    result.add(Element(result.size + 1, label, scaledBounds))
                }
            }

            // 先 addFirst 子节点，使得 stack 按文档顺序（左→右，上→下）处理
            for (i in cur.childCount - 1 downTo 0) {
                cur.getChild(i)?.let { stack.addLast(it) }
            }
        }
    }

    private fun resolveLabel(node: AccessibilityNodeInfo): String {
        val text = node.text?.toString()?.trim()?.take(30)
        if (!text.isNullOrEmpty()) return text

        val desc = node.contentDescription?.toString()?.trim()?.take(30)
        if (!desc.isNullOrEmpty()) return desc

        val rid = node.viewIdResourceName?.split("/")?.lastOrNull()?.take(20)
        if (!rid.isNullOrEmpty()) return rid

        return node.className?.toString()?.split(".")?.lastOrNull() ?: "unknown"
    }

    // ── 去重：移除完全被子节点覆盖的父元素 ───────────────────────────────────
    //
    // 思路：对于两个 clickable 节点 A 和 B，若 A.bounds ⊇ B.bounds（A 包含 B），
    // 则 A 是更粗粒度的容器，在大多数场景下 B 已经足够精确，可以删除 A。
    // 保留例外：若 A 没有任何子节点覆盖它的大部分面积（A 是独立按钮），则保留 A。

    private fun dedup(elements: List<Element>): List<Element> {
        if (elements.size <= 1) return elements

        val toRemove = mutableSetOf<Int>()   // 存放要删除的 idx

        for (i in elements.indices) {
            val a = elements[i]
            if (a.idx in toRemove) continue
            for (j in elements.indices) {
                if (i == j) continue
                val b = elements[j]
                if (b.idx in toRemove) continue
                // 如果 a 完全包含 b（a 是父，b 是子）
                if (a.bounds.contains(b.bounds)) {
                    // 计算 b 在 a 中的面积占比
                    val areaA = a.bounds.width().toLong() * a.bounds.height()
                    val areaB = b.bounds.width().toLong() * b.bounds.height()
                    if (areaA > 0 && areaB.toDouble() / areaA > 0.25) {
                        // b 面积超过 a 的 25%，认为 a 是容器行，标记移除 a
                        toRemove.add(a.idx)
                        break
                    }
                }
            }
        }

        // 重新编号
        var idx = 1
        return elements
            .filter { it.idx !in toRemove }
            .map { it.copy(idx = idx++) }
    }

    // ── 在 Bitmap 上绘制编号方框 ───────────────────────────────────────────────

    private fun drawAnnotations(src: Bitmap, elements: List<Element>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)

        val paintBorder = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            isAntiAlias = true
        }
        val paintBg = Paint().apply {
            style = Paint.Style.FILL
        }
        val paintText = Paint().apply {
            color = Color.WHITE
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            isAntiAlias = true
        }

        for (el in elements) {
            val color = PALETTE[(el.idx - 1) % PALETTE.size]
            paintBorder.color = color
            paintBg.color = color

            // 边框
            canvas.drawRect(el.bounds.toRectF(), paintBorder)

            // 编号背景小方块
            val label = "[${el.idx}]"
            val tw = paintText.measureText(label)
            val bx = el.bounds.left.toFloat()
            val by = el.bounds.top.toFloat()
            canvas.drawRect(bx, by, bx + tw + 8, by + 32, paintBg)

            // 编号文字
            canvas.drawText(label, bx + 4, by + 26, paintText)
        }

        return out
    }

    // ── 生成文字对照表 ────────────────────────────────────────────────────────

    private fun buildTextMap(elements: List<Element>): String = buildString {
        appendLine("=== 页面可点击元素（共 ${elements.size} 个）===")
        appendLine("格式：[编号] 标签  坐标(cx,cy)  bounds")
        appendLine()
        for (el in elements) {
            appendLine("[${el.idx}] ${el.label.padEnd(25)} " +
                       "tap(${el.cx},${el.cy})  ${el.bounds}")
        }
        appendLine()
        appendLine("操作说明：告知 tap(cx, cy) 坐标即可点击对应元素")
    }

    // ── 工具扩展 ──────────────────────────────────────────────────────────────

    private fun Rect.toRectF() = android.graphics.RectF(
        left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()
    )
}
