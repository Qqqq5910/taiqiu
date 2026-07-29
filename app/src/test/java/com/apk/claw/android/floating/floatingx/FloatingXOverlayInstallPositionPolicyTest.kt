package com.apk.claw.android.floating.floatingx

import com.petterp.floatingx.assist.FxGravity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingXOverlayInstallPositionPolicyTest {

    @Test
    fun resolve_usesDefaultAbsoluteCoordinatesWhenExpandedPanelHasBottomClearance() {
        val position = FloatingXOverlayInstallPositionPolicy.resolve(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1800,
            bubbleSizePx = 140,
            edgeMarginPx = 32,
            horizontalInsetPx = 16,
            panelVisible = true,
            bottomClearanceDp = 100,
            savedX = null,
            savedY = null,
        )

        assertTrue(position is FloatingXOverlayInstallPosition.ExplicitCoordinates)
        position as FloatingXOverlayInstallPosition.ExplicitCoordinates
        assertEquals(FxGravity.LEFT_OR_TOP, position.gravity)
        assertEquals(844f, position.x, 0f)
        assertEquals(600f, position.y, 0f)
    }

    @Test
    fun resolve_ignoresSavedCoordinatesWhenExpandedPanelHasBottomClearance() {
        val position = FloatingXOverlayInstallPositionPolicy.resolve(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1800,
            bubbleSizePx = 140,
            edgeMarginPx = 32,
            horizontalInsetPx = 16,
            panelVisible = true,
            bottomClearanceDp = 100,
            savedX = 123,
            savedY = 456,
        )

        assertTrue(position is FloatingXOverlayInstallPosition.ExplicitCoordinates)
        position as FloatingXOverlayInstallPosition.ExplicitCoordinates
        assertEquals(FxGravity.LEFT_OR_TOP, position.gravity)
        assertEquals(844f, position.x, 0f)
        assertEquals(600f, position.y, 0f)
    }

    @Test
    fun resolve_treatsPartialSavedPositionAsMissingAndUsesDefaultCoordinates() {
        val position = FloatingXOverlayInstallPositionPolicy.resolve(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1800,
            bubbleSizePx = 140,
            edgeMarginPx = 32,
            horizontalInsetPx = 16,
            panelVisible = true,
            bottomClearanceDp = 100,
            savedX = 123,
            savedY = null,
        )

        assertTrue(position is FloatingXOverlayInstallPosition.ExplicitCoordinates)
        position as FloatingXOverlayInstallPosition.ExplicitCoordinates
        assertEquals(844f, position.x, 0f)
        assertEquals(600f, position.y, 0f)
    }

    @Test
    fun resolve_usesDefaultCoordinatesWhenBottomClearanceIsNull() {
        val position = FloatingXOverlayInstallPositionPolicy.resolve(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1800,
            bubbleSizePx = 140,
            edgeMarginPx = 32,
            horizontalInsetPx = 16,
            panelVisible = true,
            bottomClearanceDp = null,
            savedX = null,
            savedY = null,
        )

        assertTrue(position is FloatingXOverlayInstallPosition.ExplicitCoordinates)
        position as FloatingXOverlayInstallPosition.ExplicitCoordinates
        assertEquals(FxGravity.LEFT_OR_TOP, position.gravity)
        assertEquals(844f, position.x, 0f)
        assertEquals(600f, position.y, 0f)
    }

    @Test
    fun resolve_zeroBottomClearanceStillUsesDefaultAbsoluteCoordinates() {
        val position = FloatingXOverlayInstallPositionPolicy.resolve(
            density = 2f,
            screenWidthPx = 1000,
            screenHeightPx = 1800,
            bubbleSizePx = 140,
            edgeMarginPx = 32,
            horizontalInsetPx = 16,
            panelVisible = true,
            bottomClearanceDp = 0,
            savedX = null,
            savedY = null,
        )

        assertTrue(position is FloatingXOverlayInstallPosition.ExplicitCoordinates)
        position as FloatingXOverlayInstallPosition.ExplicitCoordinates
        assertEquals(FxGravity.LEFT_OR_TOP, position.gravity)
        assertEquals(844f, position.x, 0f)
        assertEquals(600f, position.y, 0f)
    }

    @Test
    fun requiresReinstall_whenSwitchingBetweenDifferentExplicitCoordinates() {
        val oldPosition = FloatingXOverlayInstallPosition.ExplicitCoordinates(x = 1f, y = 2f)
        val newPosition = FloatingXOverlayInstallPosition.ExplicitCoordinates(x = 3f, y = 4f)

        assertTrue(FloatingXOverlayInstallPositionPolicy.requiresReinstall(oldPosition, newPosition))
    }

    @Test
    fun requiresReinstall_returnsFalseWhenExplicitCoordinatesAreUnchanged() {
        val current = FloatingXOverlayInstallPosition.ExplicitCoordinates(x = 1f, y = 2f)
        val desired = FloatingXOverlayInstallPosition.ExplicitCoordinates(x = 1f, y = 2f)

        assertFalse(FloatingXOverlayInstallPositionPolicy.requiresReinstall(current, desired))
    }
}
