package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TrainingGhostContactLeadMathTest {
    @Test
    fun keepsOriginalGhostWhenContactLeadIsZero() {
        val result = TrainingGhostContactLeadMath.adjustedGhostBall(
            targetBall = TrainingGhostContactLeadMath.Point(100.0, 200.0),
            physicalGhostBall = TrainingGhostContactLeadMath.Point(140.0, 170.0),
            targetDirectionLeadDegrees = 0.0,
            maxAbsoluteLeadDegrees = 18.0,
        )

        assertNotNull(result)
        assertEquals(140.0, result!!.x, 1e-6)
        assertEquals(170.0, result.y, 1e-6)
    }

    @Test
    fun rotatesGhostOnTheSameCollisionCircle() {
        val target = TrainingGhostContactLeadMath.Point(100.0, 200.0)
        val result = TrainingGhostContactLeadMath.adjustedGhostBall(
            targetBall = target,
            physicalGhostBall = TrainingGhostContactLeadMath.Point(140.0, 200.0),
            targetDirectionLeadDegrees = 90.0,
            maxAbsoluteLeadDegrees = 90.0,
        )

        assertNotNull(result)
        assertEquals(100.0, result!!.x, 1e-6)
        assertEquals(240.0, result.y, 1e-6)
        assertEquals(40.0, hypot(result.x - target.x, result.y - target.y), 1e-6)
    }

    @Test
    fun clampsContactLeadWithoutChangingCollisionRadius() {
        val target = TrainingGhostContactLeadMath.Point(0.0, 0.0)
        val result = TrainingGhostContactLeadMath.adjustedGhostBall(
            targetBall = target,
            physicalGhostBall = TrainingGhostContactLeadMath.Point(30.0, 0.0),
            targetDirectionLeadDegrees = 40.0,
            maxAbsoluteLeadDegrees = 10.0,
        )

        assertNotNull(result)
        assertEquals(30.0, hypot(result!!.x - target.x, result.y - target.y), 1e-6)
        assertEquals(30.0 * kotlin.math.cos(Math.toRadians(10.0)), result.x, 1e-6)
        assertEquals(30.0 * kotlin.math.sin(Math.toRadians(10.0)), result.y, 1e-6)
    }
}
