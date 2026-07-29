package com.apk.claw.android.utils

import kotlin.math.roundToInt

/**
 * Screenshot scaling helpers for APIs that accept only target width.
 */
object ScreenshotScaleUtils {

    /**
     * Computes the target width required to keep the returned screenshot's long edge
     * no larger than [maxLongEdge], while preserving aspect ratio.
     *
     * ClawAccessibilityService.takeScreenshot(timeoutMs, targetWidth) only accepts
     * a target width. Returning 0 means no scaling is needed.
     */
    fun targetWidthForMaxLongEdge(
        screenWidth: Int?,
        screenHeight: Int?,
        maxLongEdge: Int,
    ): Int {
        if (maxLongEdge <= 0) return 0
        if (screenWidth == null || screenHeight == null || screenWidth <= 0 || screenHeight <= 0) {
            return maxLongEdge
        }

        val longEdge = maxOf(screenWidth, screenHeight)
        if (longEdge <= maxLongEdge) return 0

        return if (screenWidth >= screenHeight) {
            maxLongEdge
        } else {
            (screenWidth * maxLongEdge.toDouble() / screenHeight)
                .roundToInt()
                .coerceAtLeast(1)
        }
    }
}
