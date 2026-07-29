package com.apk.claw.android.floating.model

data class FloatingOverlayButtonState(
    val text: String,
    val value: String,
    val style: FloatingOverlayButtonStyle = FloatingOverlayButtonStyle.PRIMARY,
)

enum class FloatingOverlayButtonStyle {
    PRIMARY,
    SECONDARY,
}
