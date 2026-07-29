package com.apk.claw.android.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayCloseButtonLayoutPolicyTest {

    @Test
    fun assistantCloseButton_isOverlayedAboveContent_andDoesNotReserveHeaderSpace() {
        val spec = OverlayCloseButtonLayoutPolicy.assistantPanel()

        assertTrue(spec.overlayed)
        assertTrue(spec.alignTopEnd)
        assertFalse(spec.participatesInContentLayout)
        assertTrue(spec.zIndex > 0f)
        assertEquals(16, spec.endPaddingDp)
        assertEquals(14, spec.topPaddingDp)
    }

    @Test
    fun floatingCloseButton_isOverlayedAboveContent_andDoesNotReserveHeaderSpace() {
        val spec = OverlayCloseButtonLayoutPolicy.floatingPanel()

        assertTrue(spec.overlayed)
        assertTrue(spec.alignTopEnd)
        assertFalse(spec.participatesInContentLayout)
        assertTrue(spec.zIndex > 0f)
    }
}
