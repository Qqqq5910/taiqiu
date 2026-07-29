package com.apk.claw.android.tool.impl

import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 截图 + 可点击元素扫描工具（多模态版）。
 *
 * 执行步骤：
 *  1. 截取 720p 截图，遍历无障碍树收集所有 clickable 节点
 *  2. 去重（移除被子节点覆盖的父容器行）
 *  3. 在 Bitmap 上绘制编号方框并保存 PNG：
 *       /sdcard/Android/data/com.apk.claw.android/files/page_elements/annotated_<ts>.png
 *  4. 返回 ToolResult.successWithImage：
 *       - data     = 元素编号对照表（文字）
 *       - imageBase64 = 标注图 PNG base64，LLM 可直接查看
 *
 * 返回格式示例：
 *   === 页面可点击元素（共 18 个）===
 *   [1]  返回                       tap(49,166)    [0,106][99,227]
 *   [2]  全部消息                    tap(540,166)   [427,106][654,227]
 *   ...
 */
class CaptureUiTool : BaseTool() {

    override fun getName()        = "capture_ui"
    override fun getDisplayName() = "截图并扫描可点击元素"

    override fun getDescriptionEN() =
        "Capture a screenshot of the current screen and identify all clickable UI elements. " +
        "Returns a numbered element list with tap coordinates (cx, cy) as text, " +
        "AND an annotated PNG image (numbered bounding boxes) visible to the LLM. " +
        "Use this when you need to see the current screen and decide where to tap. " +
        "After calling this tool, the image and element list will be provided together " +
        "so you can match visual elements to coordinates and call tap(x, y)."

    override fun getDescriptionCN() =
        "截取当前屏幕截图并扫描所有可点击元素。" +
        "返回带编号的元素列表（文字）和标注截图（图片直接发给 LLM 查看）。" +
        "图片中的数字编号与文字列表一一对应，" +
        "根据图片内容选择目标元素编号，再用对应 tap(cx, cy) 坐标点击。"

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val result = PageElementsHelper.capture(service)
            ?: return ToolResult.error("截图失败，请确认 Android 版本 ≥ 11（API 30）")

        val textData = buildString {
            append(result.textMap)
            append("\n图片已保存: ${result.imagePath}")
        }

        return ToolResult.successWithImage(
            data        = textData,
            imageBase64 = result.imageBase64,
            mimeType    = "image/jpeg",
        )
    }
}
