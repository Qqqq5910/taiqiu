package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object TapOnlyAimCorrectionMath {
    data class Solution(
        val targetResidualRadians: Double,
        val cueResponsePerTargetRadian: Double,
        val rawCueDeltaRadians: Double,
        val appliedCueDeltaRadians: Double,
        val correctedCueAngleRadians: Double,
    )

    fun solve(
        cueX: Double,
        cueY: Double,
        targetX: Double,
        targetY: Double,
        ballRadius: Double,
        desiredTargetAngleRadians: Double,
        observedTargetAngleRadians: Double,
        currentCueAngleRadians: Double,
        probeAngleRadians: Double,
        maxCueStepRadians: Double,
        maxTargetResidualRadians: Double,
        minCueResponseMagnitude: Double,
        maxCueResponseMagnitude: Double,
    ): Solution? {
        if (!cueX.isFinite() || !cueY.isFinite() || !targetX.isFinite() || !targetY.isFinite()) return null
        if (!ballRadius.isFinite() || ballRadius <= 0.0) return null
        if (!desiredTargetAngleRadians.isFinite() || !observedTargetAngleRadians.isFinite() || !currentCueAngleRadians.isFinite()) return null
        if (!probeAngleRadians.isFinite() || probeAngleRadians <= 0.0) return null
        if (!maxCueStepRadians.isFinite() || maxCueStepRadians <= 0.0) return null
        if (!maxTargetResidualRadians.isFinite() || maxTargetResidualRadians <= 0.0) return null

        val targetResidual = normalizeSignedLineAngle(desiredTargetAngleRadians - observedTargetAngleRadians)
        if (abs(targetResidual) > maxTargetResidualRadians) return null

        val cueAngleMinus = cueAngleForTargetDirection(
            cueX = cueX,
            cueY = cueY,
            targetX = targetX,
            targetY = targetY,
            ballRadius = ballRadius,
            targetAngleRadians = desiredTargetAngleRadians - probeAngleRadians,
        )
        val cueAnglePlus = cueAngleForTargetDirection(
            cueX = cueX,
            cueY = cueY,
            targetX = targetX,
            targetY = targetY,
            ballRadius = ballRadius,
            targetAngleRadians = desiredTargetAngleRadians + probeAngleRadians,
        )
        val cueResponse = normalizeSignedAngle(cueAnglePlus - cueAngleMinus) / (probeAngleRadians * 2.0)
        if (!cueResponse.isFinite() || abs(cueResponse) !in minCueResponseMagnitude..maxCueResponseMagnitude) return null

        val rawCueDelta = cueResponse * targetResidual
        val appliedCueDelta = rawCueDelta.coerceIn(-maxCueStepRadians, maxCueStepRadians)
        return Solution(
            targetResidualRadians = targetResidual,
            cueResponsePerTargetRadian = cueResponse,
            rawCueDeltaRadians = rawCueDelta,
            appliedCueDeltaRadians = appliedCueDelta,
            correctedCueAngleRadians = normalizeSignedAngle(currentCueAngleRadians + appliedCueDelta),
        )
    }

    private fun cueAngleForTargetDirection(
        cueX: Double,
        cueY: Double,
        targetX: Double,
        targetY: Double,
        ballRadius: Double,
        targetAngleRadians: Double,
    ): Double {
        val ghostX = targetX - cos(targetAngleRadians) * ballRadius * 2.0
        val ghostY = targetY - sin(targetAngleRadians) * ballRadius * 2.0
        return atan2(ghostY - cueY, ghostX - cueX)
    }

    private fun normalizeSignedAngle(angle: Double): Double {
        var normalized = angle
        val fullTurn = Math.PI * 2.0
        while (normalized <= -Math.PI) normalized += fullTurn
        while (normalized > Math.PI) normalized -= fullTurn
        return normalized
    }

    private fun normalizeSignedLineAngle(angle: Double): Double {
        var normalized = normalizeSignedAngle(angle)
        if (normalized > Math.PI / 2.0) normalized -= Math.PI
        if (normalized < -Math.PI / 2.0) normalized += Math.PI
        return normalized
    }
}
