package com.apk.claw.android.apps.douyin

import com.apk.claw.android.tool.ToolResult

private const val POPUP_BLOCK_HINT = "可能被青少年模式弹窗、更新弹窗、广告弹窗或其它系统弹窗遮挡；" +
    "如果看到更新弹窗不要更新，选择取消/以后再说；青少年或广告弹窗点取消或 X，处理后重新执行 tool。"

fun popupBlockedError(message: String): ToolResult = ToolResult.error(message.appendPopupBlockHint())

fun String.appendPopupBlockHint(): String {
    val normalizedMessage = trim().trimEnd('。', '；', ';')
    return "$normalizedMessage。$POPUP_BLOCK_HINT"
}
