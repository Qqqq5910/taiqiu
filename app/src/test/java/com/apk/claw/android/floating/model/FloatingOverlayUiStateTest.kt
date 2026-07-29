package com.apk.claw.android.floating.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayUiStateTest {

    @Test
    fun defaultPanelContent_isNullForBubbleOnlyState() {
        val state = FloatingOverlayUiState(
            overlayId = "overlay_default",
        )

        assertNull(state.panelContent)
        assertTrue(state.bubbleVisible)
        assertEquals(false, state.panelVisible)
        assertNull(state.preferredPanelWidthDp)
        assertNull(state.preferredPanelHeightDp)
        assertNull(state.bottomClearanceDp)
        assertNull(state.bubbleBadge)
    }
}
