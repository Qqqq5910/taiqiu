package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs

object TargetPredictionIdentityMath {
    data class Result(
        val physicsTargetDirectionErrorDeg: Double?,
        val targetPocketDirectionErrorDeg: Double?,
        val impactGeometryDirectionErrorDeg: Double?,
        val observedTargetLineAnchoredToImpact: Boolean,
        val observedTargetLineMatchesImpactGeometry: Boolean,
        val predictionLineIdentityConfirmed: Boolean,
        val observedLineMatchesPocket: Boolean,
    )

    fun evaluate(
        plannedPocketDirectionRadians: Double,
        physicsTargetDirectionRadians: Double?,
        observedTargetPredictionDirectionRadians: Double?,
        targetPredictionStrongEnough: Boolean,
        observedTargetLineAnchoredToImpact: Boolean,
        maxImpactDirectionErrorDegrees: Double,
        maxPocketDirectionErrorDegrees: Double,
    ): Result {
        val physicsTargetDirectionErrorDeg = physicsTargetDirectionRadians?.let {
            directedAngleErrorDegrees(plannedPocketDirectionRadians, it)
        }
        val targetPocketDirectionErrorDeg = observedTargetPredictionDirectionRadians?.let {
            directedAngleErrorDegrees(plannedPocketDirectionRadians, it)
        }
        val impactGeometryDirectionErrorDeg = if (
            physicsTargetDirectionRadians != null && observedTargetPredictionDirectionRadians != null
        ) {
            directedAngleErrorDegrees(physicsTargetDirectionRadians, observedTargetPredictionDirectionRadians)
        } else {
            null
        }
        val observedTargetLineMatchesImpactGeometry = impactGeometryDirectionErrorDeg != null &&
            impactGeometryDirectionErrorDeg <= maxImpactDirectionErrorDegrees
        val predictionLineIdentityConfirmed = targetPredictionStrongEnough &&
            observedTargetLineAnchoredToImpact &&
            observedTargetLineMatchesImpactGeometry
        val observedLineMatchesPocket = predictionLineIdentityConfirmed &&
            targetPocketDirectionErrorDeg != null &&
            targetPocketDirectionErrorDeg <= maxPocketDirectionErrorDegrees

        return Result(
            physicsTargetDirectionErrorDeg = physicsTargetDirectionErrorDeg,
            targetPocketDirectionErrorDeg = targetPocketDirectionErrorDeg,
            impactGeometryDirectionErrorDeg = impactGeometryDirectionErrorDeg,
            observedTargetLineAnchoredToImpact = observedTargetLineAnchoredToImpact,
            observedTargetLineMatchesImpactGeometry = observedTargetLineMatchesImpactGeometry,
            predictionLineIdentityConfirmed = predictionLineIdentityConfirmed,
            observedLineMatchesPocket = observedLineMatchesPocket,
        )
    }

    private fun directedAngleErrorDegrees(firstRadians: Double, secondRadians: Double): Double =
        Math.toDegrees(abs(normalizeSignedAngle(firstRadians - secondRadians)))

    private fun normalizeSignedAngle(angleRadians: Double): Double {
        var normalized = angleRadians
        while (normalized <= -Math.PI) normalized += 2.0 * Math.PI
        while (normalized > Math.PI) normalized -= 2.0 * Math.PI
        return normalized
    }
}
