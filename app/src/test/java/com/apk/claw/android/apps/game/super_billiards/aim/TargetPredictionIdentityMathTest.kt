package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetPredictionIdentityMathTest {
    @Test
    fun matchingPhysicsAndObservedTargetLineCanConfirmPocketPath() {
        val result = TargetPredictionIdentityMath.evaluate(
            plannedPocketDirectionRadians = Math.toRadians(151.44),
            physicsTargetDirectionRadians = Math.toRadians(151.1),
            observedTargetPredictionDirectionRadians = Math.toRadians(151.8),
            targetPredictionStrongEnough = true,
            observedTargetLineAnchoredToImpact = true,
            maxImpactDirectionErrorDegrees = 4.0,
            maxPocketDirectionErrorDegrees = 3.5,
        )

        assertTrue(result.observedTargetLineMatchesImpactGeometry)
        assertTrue(result.predictionLineIdentityConfirmed)
        assertTrue(result.observedLineMatchesPocket)
    }

    @Test
    fun thirdShotStyleHorizontalTargetLineCannotPassBottomLeftPocketGate() {
        val result = TargetPredictionIdentityMath.evaluate(
            plannedPocketDirectionRadians = Math.toRadians(151.44),
            physicsTargetDirectionRadians = Math.toRadians(180.0),
            observedTargetPredictionDirectionRadians = Math.toRadians(180.0),
            targetPredictionStrongEnough = true,
            observedTargetLineAnchoredToImpact = true,
            maxImpactDirectionErrorDegrees = 4.0,
            maxPocketDirectionErrorDegrees = 3.5,
        )

        assertTrue(result.predictionLineIdentityConfirmed)
        assertFalse(result.observedLineMatchesPocket)
    }

    @Test
    fun targetLineWithoutImpactGeometryCannotConfirmItsIdentity() {
        val result = TargetPredictionIdentityMath.evaluate(
            plannedPocketDirectionRadians = Math.toRadians(151.44),
            physicsTargetDirectionRadians = null,
            observedTargetPredictionDirectionRadians = Math.toRadians(151.44),
            targetPredictionStrongEnough = true,
            observedTargetLineAnchoredToImpact = true,
            maxImpactDirectionErrorDegrees = 4.0,
            maxPocketDirectionErrorDegrees = 3.5,
        )

        assertFalse(result.predictionLineIdentityConfirmed)
        assertFalse(result.observedLineMatchesPocket)
    }
}
