package com.apk.claw.android.floating.floatingx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingXOverlayLayoutPolicyTest {

    @Test
    fun resolve_whenExpanded_placesPanelBelowTopStartBubble() {
        val spec = FloatingXOverlayLayoutPolicy.resolve(isExpanded = true)

        assertTrue(spec.panelVisible)
        assertTrue(spec.bubbleAnchoredTopStart)
        assertTrue(spec.panelPlacedBelowBubble)
        assertEquals(82, spec.panelTopOffsetDp)
    }

    @Test
    fun resolve_whenCollapsed_hidesPanelWithoutPanelOffset() {
        val spec = FloatingXOverlayLayoutPolicy.resolve(isExpanded = false)

        assertFalse(spec.panelVisible)
        assertTrue(spec.bubbleAnchoredTopStart)
        assertTrue(spec.panelPlacedBelowBubble)
        assertEquals(0, spec.panelTopOffsetDp)
    }

    @Test
    fun expandedWindowLayout_clampsHostYAndUsesSafeWidth() {
        val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 400,
            screenHeightPx = 900,
            currentY = 850,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelHeightDp = 200,
            bottomClearanceDp = null,
        )

        assertEquals(16, layout.hostX)
        assertEquals(296, layout.hostY)
        assertEquals(368, layout.panelWidthPx)
        assertEquals(672, layout.panelMaxHeightPx)
        assertTrue(layout.panelVisible)
    }

    @Test
    fun expandedWindowLayout_usesPreferredPanelWidthWhenProvidedAndClampsToSafeWidth() {
        val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1400,
            currentY = 100,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 548,
        )

        assertEquals(16, layout.hostX)
        assertEquals(774, layout.panelWidthPx)
        assertEquals(1172, layout.panelMaxHeightPx)
    }

    @Test
    fun expandedWindowLayout_clampsPreferredPanelWidthToSafeWidth() {
        val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 400,
            screenHeightPx = 900,
            currentY = 100,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 548,
        )

        assertEquals(368, layout.panelWidthPx)
    }

    @Test
    fun expandedWindowLayout_usesBottomClearanceAsExactTargetAndIgnoresCurrentY() {
        val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1400,
            currentY = 24,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 214,
            bottomClearanceDp = 100,
        )

        assertEquals(16, layout.hostX)
        assertEquals(568, layout.hostY)
        assertEquals(774, layout.panelWidthPx)
        assertEquals(1172, layout.panelMaxHeightPx)
    }

    @Test
    fun expandedWindowLayout_zeroBottomClearanceStillAnchorsToSafeArea() {
        val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1400,
            currentY = 24,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 214,
            bottomClearanceDp = 0,
        )

        assertEquals(768, layout.hostY)
    }

    @Test
    fun expandedWindowLayout_usesActualHostHeightForBottomClearanceWhenMeasured() {
        val layoutWith100Clearance = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1400,
            currentY = 24,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 548,
            bottomClearanceDp = 100,
            actualHostHeightPx = 520,
        )
        val layoutWith200Clearance = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1400,
            currentY = 24,
            topInsetPx = 24,
            bottomInsetPx = 40,
            preferredPanelWidthDp = 387,
            preferredPanelHeightDp = 548,
            bottomClearanceDp = 200,
            actualHostHeightPx = 520,
        )

        assertEquals(640, layoutWith100Clearance.hostY)
        assertEquals(440, layoutWith200Clearance.hostY)
        assertEquals(200, layoutWith100Clearance.hostY - layoutWith200Clearance.hostY)
    }

    @Test
    fun collapsedHostX_keepsBubbleWithinHorizontalInsets() {
        assertEquals(
            16,
            FloatingXOverlayLayoutPolicy.collapsedHostX(
                density = 2f,
                currentX = -20,
                screenWidthPx = 400,
            ),
        )
        assertEquals(
            244,
            FloatingXOverlayLayoutPolicy.collapsedHostX(
                density = 2f,
                currentX = 360,
                screenWidthPx = 400,
            ),
        )
    }
}
