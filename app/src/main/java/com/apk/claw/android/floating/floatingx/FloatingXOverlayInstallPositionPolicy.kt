package com.apk.claw.android.floating.floatingx

import com.petterp.floatingx.assist.FxGravity
import kotlin.math.roundToInt

internal sealed interface FloatingXOverlayInstallPosition {
    val gravity: FxGravity

    data class ExplicitCoordinates(
        val x: Float,
        val y: Float,
        override val gravity: FxGravity = FxGravity.LEFT_OR_TOP,
    ) : FloatingXOverlayInstallPosition

    data class GravityOffset(
        override val gravity: FxGravity,
        val offsetX: Float,
        val offsetY: Float,
    ) : FloatingXOverlayInstallPosition
}

internal object FloatingXOverlayInstallPositionPolicy {

    fun resolve(
        density: Float,
        screenWidthPx: Int,
        screenHeightPx: Int,
        bubbleSizePx: Int,
        edgeMarginPx: Int,
        horizontalInsetPx: Int,
        panelVisible: Boolean,
        bottomClearanceDp: Int?,
        savedX: Int?,
        savedY: Int?,
    ): FloatingXOverlayInstallPosition {
        if (bottomClearanceDp == null && savedX != null && savedY != null) {
            return FloatingXOverlayInstallPosition.ExplicitCoordinates(
                x = savedX.toFloat(),
                y = savedY.toFloat(),
            )
        }

        val defaultX = FloatingXOverlayLayoutPolicy.collapsedHostX(
            density = density,
            currentX = screenWidthPx - horizontalInsetPx - bubbleSizePx,
            screenWidthPx = screenWidthPx,
        )
        val defaultY = (screenHeightPx / 3).coerceAtLeast(edgeMarginPx)
        return FloatingXOverlayInstallPosition.ExplicitCoordinates(
            x = defaultX.toFloat(),
            y = defaultY.toFloat(),
        )
    }

    fun requiresReinstall(
        current: FloatingXOverlayInstallPosition?,
        desired: FloatingXOverlayInstallPosition,
    ): Boolean {
        return current != null && current != desired
    }

    private fun dpToPx(dp: Int, density: Float): Int = (dp * density).roundToInt()
}
