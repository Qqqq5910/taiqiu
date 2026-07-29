package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TapOnlyAimCorrectionMathTest {
    @Test
    fun secondShotResidualMovesCueTowardValidPurpleBallPotLine() {
        val solution = TapOnlyAimCorrectionMath.solve(
            cueX = 1141.0,
            cueY = 390.0,
            targetX = 1383.0,
            targetY = 325.0,
            ballRadius = 20.27,
            desiredTargetAngleRadians = Math.toRadians(-6.19),
            observedTargetAngleRadians = Math.toRadians(2.8070290407309435),
            currentCueAngleRadians = Math.toRadians(-16.803276402035745),
            probeAngleRadians = Math.toRadians(1.0),
            maxCueStepRadians = Math.toRadians(3.0),
            maxTargetResidualRadians = Math.toRadians(20.0),
            minCueResponseMagnitude = 0.01,
            maxCueResponseMagnitude = 1.5,
        )

        assertNotNull(solution)
        assertEquals(-8.997029040730943, Math.toDegrees(solution!!.targetResidualRadians), 1e-6)
        assertEquals(-0.1892234589226877, solution.cueResponsePerTargetRadian, 1e-6)
        assertEquals(1.70244895511498, Math.toDegrees(solution.appliedCueDeltaRadians), 1e-6)
        assertEquals(-15.100827446920768, Math.toDegrees(solution.correctedCueAngleRadians), 1e-6)
    }

    @Test
    fun rejectsResidualOutsideSafeCorrectionRange() {
        val solution = TapOnlyAimCorrectionMath.solve(
            cueX = 1141.0,
            cueY = 390.0,
            targetX = 1383.0,
            targetY = 325.0,
            ballRadius = 20.27,
            desiredTargetAngleRadians = Math.toRadians(-6.19),
            observedTargetAngleRadians = Math.toRadians(30.0),
            currentCueAngleRadians = Math.toRadians(-16.8),
            probeAngleRadians = Math.toRadians(1.0),
            maxCueStepRadians = Math.toRadians(3.0),
            maxTargetResidualRadians = Math.toRadians(20.0),
            minCueResponseMagnitude = 0.01,
            maxCueResponseMagnitude = 1.5,
        )

        assertNull(solution)
    }
}
