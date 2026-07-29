package com.apk.claw.android.floating.floatingx

import kotlin.math.min
import kotlin.math.roundToInt

private const val BUBBLE_SIZE_DP = 70
private const val PANEL_GAP_DP = 12
private const val HORIZONTAL_EDGE_INSET_DP = 8

internal data class FloatingXOverlayLayoutSpec(
    val panelVisible: Boolean,
    val bubbleAnchoredTopStart: Boolean,
    val panelPlacedBelowBubble: Boolean,
    val panelTopOffsetDp: Int,
)

internal data class FloatingXOverlayWindowLayout(
    val hostX: Int,
    val hostY: Int,
    val panelWidthPx: Int,
    val panelMaxHeightPx: Int,
    val panelVisible: Boolean,
)

internal object FloatingXOverlayLayoutPolicy {

    fun resolve(isExpanded: Boolean): FloatingXOverlayLayoutSpec {
        return FloatingXOverlayLayoutSpec(
            panelVisible = isExpanded,
            bubbleAnchoredTopStart = true,
            panelPlacedBelowBubble = true,
            panelTopOffsetDp = if (isExpanded) BUBBLE_SIZE_DP + PANEL_GAP_DP else 0,
        )
    }

    fun resolveExpandedWindowLayout(
        density: Float,
        screenWidthPx: Int,
        screenHeightPx: Int,
        currentY: Int,
        topInsetPx: Int,
        bottomInsetPx: Int,
        preferredPanelWidthDp: Int? = null,
        preferredPanelHeightDp: Int,
        bottomClearanceDp: Int? = null,
        actualHostHeightPx: Int? = null,
    ): FloatingXOverlayWindowLayout {
        val horizontalInsetPx = dpToPx(HORIZONTAL_EDGE_INSET_DP, density)
        val bubbleSizePx = dpToPx(BUBBLE_SIZE_DP, density)
        val panelGapPx = dpToPx(PANEL_GAP_DP, density)
        val panelTopOffsetPx = bubbleSizePx + panelGapPx
        val preferredPanelHeightPx = dpToPx(preferredPanelHeightDp, density)
        val safePanelWidthPx = (screenWidthPx - horizontalInsetPx * 2).coerceAtLeast(0)
        val panelWidthPx = preferredPanelWidthDp
            ?.let { min(dpToPx(it, density), safePanelWidthPx) }
            ?: safePanelWidthPx
        val availablePanelHeightPx = (screenHeightPx - topInsetPx - bottomInsetPx - panelTopOffsetPx)
            .coerceAtLeast(0)
        val positioningPanelHeightPx = min(preferredPanelHeightPx, availablePanelHeightPx)
        val estimatedHostHeightPx = panelTopOffsetPx + positioningPanelHeightPx
        val positioningHostHeightPx = actualHostHeightPx
            ?.takeIf { it > 0 }
            ?: estimatedHostHeightPx
        val maxHostY = (screenHeightPx - bottomInsetPx - positioningHostHeightPx)
            .coerceAtLeast(topInsetPx)
        val bottomClearancePx = bottomClearanceDp?.let { dpToPx(it.coerceAtLeast(0), density) }
        val hostY = if (bottomClearancePx != null) {
            val targetHostY = screenHeightPx -
                bottomInsetPx -
                bottomClearancePx -
                positioningHostHeightPx
            targetHostY.coerceIn(topInsetPx, maxHostY)
        } else {
            currentY.coerceIn(topInsetPx, maxHostY)
        }

        return FloatingXOverlayWindowLayout(
            hostX = horizontalInsetPx,
            hostY = hostY,
            panelWidthPx = panelWidthPx,
            panelMaxHeightPx = availablePanelHeightPx,
            panelVisible = true,
        )
    }

    fun collapsedHostX(density: Float, currentX: Int, screenWidthPx: Int): Int {
        val horizontalInsetPx = dpToPx(HORIZONTAL_EDGE_INSET_DP, density)
        val bubbleSizePx = dpToPx(BUBBLE_SIZE_DP, density)
        val maxX = (screenWidthPx - horizontalInsetPx - bubbleSizePx).coerceAtLeast(horizontalInsetPx)
        return currentX.coerceIn(horizontalInsetPx, maxX)
    }

    private fun dpToPx(dp: Int, density: Float): Int = (dp * density).roundToInt()
}
