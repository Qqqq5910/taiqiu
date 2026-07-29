package com.apk.claw.android.floating.floatingx

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingXOverlayTapPolicyTest {

    @Test
    fun onBubbleClick_treatsSecondClickWithinTimeoutAsDoubleClick() {
        val policy = FloatingXOverlayTapPolicy(doubleTapTimeoutMs = 300L)

        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_000L))
        assertEquals(FloatingXOverlayTapAction.DoubleTap, policy.onBubbleClick(1_250L))
    }

    @Test
    fun onBubbleClick_treatsSecondClickAfterTimeoutAsSingleClick() {
        val policy = FloatingXOverlayTapPolicy(doubleTapTimeoutMs = 300L)

        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_000L))
        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_301L))
    }

    @Test
    fun onBubbleClick_requiresFreshPairAfterDoubleClick() {
        val policy = FloatingXOverlayTapPolicy(doubleTapTimeoutMs = 300L)

        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_000L))
        assertEquals(FloatingXOverlayTapAction.DoubleTap, policy.onBubbleClick(1_200L))
        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_300L))
    }

    @Test
    fun onBubbleClick_treatsSecondClickExactlyAtTimeoutAsDoubleClick() {
        val policy = FloatingXOverlayTapPolicy(doubleTapTimeoutMs = 300L)

        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_000L))
        assertEquals(FloatingXOverlayTapAction.DoubleTap, policy.onBubbleClick(1_300L))
    }

    @Test
    fun onBubbleClick_usesTimedOutSecondClickAsFirstClickOfNextPair() {
        val policy = FloatingXOverlayTapPolicy(doubleTapTimeoutMs = 300L)

        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_000L))
        assertEquals(FloatingXOverlayTapAction.SingleTap, policy.onBubbleClick(1_301L))
        assertEquals(FloatingXOverlayTapAction.DoubleTap, policy.onBubbleClick(1_500L))
    }
}
