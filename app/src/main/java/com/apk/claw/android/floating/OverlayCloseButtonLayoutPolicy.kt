package com.apk.claw.android.floating

data class OverlayCloseButtonLayoutSpec(
    val overlayed: Boolean,
    val alignTopEnd: Boolean,
    val participatesInContentLayout: Boolean,
    val zIndex: Float,
    val topPaddingDp: Int,
    val endPaddingDp: Int,
)

object OverlayCloseButtonLayoutPolicy {

    fun assistantPanel(): OverlayCloseButtonLayoutSpec {
        return OverlayCloseButtonLayoutSpec(
            overlayed = true,
            alignTopEnd = true,
            participatesInContentLayout = false,
            zIndex = 1f,
            topPaddingDp = 14,
            endPaddingDp = 16,
        )
    }

    fun floatingPanel(): OverlayCloseButtonLayoutSpec {
        return OverlayCloseButtonLayoutSpec(
            overlayed = true,
            alignTopEnd = true,
            participatesInContentLayout = false,
            zIndex = 1f,
            topPaddingDp = 8,
            endPaddingDp = 8,
        )
    }
}
