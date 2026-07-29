package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Test

class AngleMathTest {
    @Test
    fun transitionAcrossPositiveBoundary() {
        assertEquals(
            2.0,
            AngleMath.transitionDeltaDeg(179.0, -179.0),
            1e-9,
        )
    }

    @Test
    fun transitionAcrossNegativeBoundary() {
        assertEquals(
            -2.0,
            AngleMath.transitionDeltaDeg(-179.0, 179.0),
            1e-9,
        )
    }

    @Test
    fun clockwiseChangeIsPositive() {
        assertEquals(
            10.0,
            AngleMath.transitionDeltaDeg(10.0, 20.0),
            1e-9,
        )
    }

    @Test
    fun counterClockwiseChangeIsNegative() {
        assertEquals(
            -10.0,
            AngleMath.transitionDeltaDeg(20.0, 10.0),
            1e-9,
        )
    }

    @Test
    fun normalizePositive180ToNegative180() {
        assertEquals(
            -180.0,
            AngleMath.normalizeDeg(180.0),
            1e-9,
        )
    }

    @Test
    fun differenceUsesTargetMinusCurrent() {
        assertEquals(
            -20.0,
            AngleMath.differenceDeg(-170.0, -150.0),
            1e-9,
        )
    }

    @Test
    fun conventionMatchesPhaseOneProtocol() {
        assertEquals("screen", AngleConvention.COORDINATE_FRAME)
        assertEquals("cue_ball_center", AngleConvention.ORIGIN)
        assertEquals("screen_right", AngleConvention.POSITIVE_X)
        assertEquals("screen_down", AngleConvention.POSITIVE_Y)
        assertEquals("atan2(dy, dx)", AngleConvention.ANGLE_SOURCE)
        assertEquals("screen_clockwise", AngleConvention.POSITIVE_ROTATION)
        assertEquals(-180.0, AngleConvention.RANGE_MIN_DEG, 1e-9)
        assertEquals(180.0, AngleConvention.RANGE_MAX_DEG_EXCLUSIVE, 1e-9)
    }
}
