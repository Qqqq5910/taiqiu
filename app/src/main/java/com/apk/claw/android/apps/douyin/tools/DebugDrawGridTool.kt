package com.apk.claw.android.apps.douyin.tools

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Environment
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.utils.XLog
import com.apk.claw.android.apps.douyin.utils.DouyinUiUtils
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 调试工具：截图并在 9 宫格位置画框，保存到手机存储中。
 * 使用公共工具类 DouyinUiUtils 获取 3x3 约束后的麦位。
 * 路径：/sdcard/Download/dynamic_grid_timestamp.png
 */
class DebugDrawGridTool : BaseTool() {

    override fun getName() = "dy_debug_draw_grid"
    override fun getDisplayName() = "抖音-调试-绘制9宫格"
    override fun getDescriptionEN() = "Takes a screenshot and draws the 9-grid layout boxes for verification using common logic."
    override fun getDescriptionCN() = "截取当前屏幕并在识别出的9宫格位置绘制绿框，采用公共 3x3 约束逻辑，保存到手机Download文件夹中用于验证坐标准确性。"

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")
            

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        
        // 使用公共工具类获取经过 3x3 约束后的麦位
        val finalSlots = DouyinUiUtils.getChatroomMicSlots(service, screenW, screenH)


        val bitmap = service.takeScreenshot(5000)
        if (bitmap == null) {
            return ToolResult.error("Failed to take screenshot")
        }

        val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutableBitmap)
        val paint = Paint().apply {
            color = Color.GREEN
            style = Paint.Style.STROKE
            strokeWidth = 8f
        }
        val textPaint = Paint().apply {
            color = Color.YELLOW
            textSize = 50f
            isFakeBoldText = true
        }

        for ((index, rect) in finalSlots.withIndex()) {
            canvas.drawRect(rect, paint)
            canvas.drawText("#${index + 1}", (rect.left + 20).toFloat(), (rect.top + 60).toFloat(), textPaint)
        }

        // 保存文件
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "dynamic_grid_$timeStamp.png"
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val file = File(downloadDir, fileName)

        return try {
            FileOutputStream(file).use { out ->
                mutableBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            ToolResult.success(mapOf(
                "message" to "Grid detection with 3x3 constraint completed",
                "path" to file.absolutePath,
                "detected_count" to finalSlots.size,
                "slots" to finalSlots.map { "[${it.left}, ${it.top}][${it.right}, ${it.bottom}]" }
            ))
        } catch (e: Exception) {
            XLog.e("DebugDrawGridTool", "Failed to save image", e)
            ToolResult.error("Failed to save image: ${e.message}")
        } finally {
            bitmap.recycle()
            mutableBitmap.recycle()
        }
    }
}
