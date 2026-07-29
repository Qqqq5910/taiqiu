package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrainingGhostTapMathTest {
    @Test
    fun preservesPhysicalGhostPointWithoutLead() {
        val point = TrainingGhostTapMath.calibratedTapPoint(
            cueBall = TrainingGhostTapMath.Point(10.0, 20.0),
            physicalGhostBall = TrainingGhostTapMath.Point(40.0, 60.0),
            angularLeadDegrees = 0.0,
            radialLeadPixels = 0.0,
            maxAbsoluteLeadDegrees = 12.0,
            maxAbsoluteRadialLeadPixels = 20.0,
        )

        requireNotNull(point)
        assertEquals(40.0, point.x, 1e-6)
        assertEquals(60.0, point.y, 1e-6)
    }

    @Test
    fun rotatesTapRayAroundCueBallAndClampsLead() {
        val point = TrainingGhostTapMath.calibratedTapPoint(
            cueBall = TrainingGhostTapMath.Point(0.0, 0.0),
            physicalGhostBall = TrainingGhostTapMath.Point(100.0, 0.0),
            angularLeadDegrees = 90.0,
            radialLeadPixels = 20.0,
            maxAbsoluteLeadDegrees = 30.0,
            maxAbsoluteRadialLeadPixels = 8.0,
        )

        requireNotNull(point)
        assertEquals(93.5307, point.x, 1e-3)
        assertEquals(54.0, point.y, 1e-3)
    }

    @Test
    fun rejectsDegenerateRay() {
        val point = TrainingGhostTapMath.calibratedTapPoint(
            cueBall = TrainingGhostTapMath.Point(10.0, 10.0),
            physicalGhostBall = TrainingGhostTapMath.Point(10.0, 10.0),
            angularLeadDegrees = 1.0,
            radialLeadPixels = 1.0,
            maxAbsoluteLeadDegrees = 12.0,
            maxAbsoluteRadialLeadPixels = 20.0,
        )

        assertNull(point)
    }
}
