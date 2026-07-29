package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sin

object NearContactTapMath {
    enum class Response {
        ACCEPTED,
        NO_RESPONSE,
        REVERSED,
        OVERSHOT,
    }

    data class Point(
        val x: Double,
        val y: Double,
    )

    data class AngularTapCommand(
        val tapAngleBeforeRadians: Double,
        val tapAngleAfterRadians: Double,
        val tapAngleDeltaRadians: Double,
        val tapRadiusBeforePx: Double,
        val tapRadiusAfterPx: Double,
        val tapRadialDeltaPx: Double,
        val tapTangentialDeltaPx: Double,
        val expectedCueDeltaRadians: Double,
        val tapPointBefore: Point,
        val tapPointAfter: Point,
        val commandValid: Boolean,
    )

    data class CueResponseAssessment(
        val response: Response,
        val expectedCueDeltaRadians: Double,
        val observedCueDeltaRadians: Double,
        val cueResponseRatio: Double?,
        val cueDirectionChanged: Boolean,
        val cueDirectionMovedExpected: Boolean,
        val cueDirectionOvershot: Boolean,
    )

    data class TapDistance(
        val distanceFromCuePx: Double,
        val backoffFromGhostPx: Double,
    )

    fun diagnoseAngularTapCommand(
        cuePoint: Point,
        tapPointBefore: Point,
        tapPointAfter: Point,
        expectedCueDeltaRadians: Double,
        meaningfulAngleThresholdRadians: Double,
        minimumTapAngleDeltaRadians: Double,
        minimumTangentialMovePx: Double,
    ): AngularTapCommand? {
        if (!cuePoint.x.isFinite() || !cuePoint.y.isFinite() ||
            !tapPointBefore.x.isFinite() || !tapPointBefore.y.isFinite() ||
            !tapPointAfter.x.isFinite() || !tapPointAfter.y.isFinite() ||
            !expectedCueDeltaRadians.isFinite() || !meaningfulAngleThresholdRadians.isFinite() ||
            !minimumTapAngleDeltaRadians.isFinite() || !minimumTangentialMovePx.isFinite() ||
            meaningfulAngleThresholdRadians < 0.0 || minimumTapAngleDeltaRadians < 0.0 ||
            minimumTangentialMovePx < 0.0
        ) {
            return null
        }

        val beforeDeltaX = tapPointBefore.x - cuePoint.x
        val beforeDeltaY = tapPointBefore.y - cuePoint.y
        val afterDeltaX = tapPointAfter.x - cuePoint.x
        val afterDeltaY = tapPointAfter.y - cuePoint.y
        val tapRadiusBeforePx = kotlin.math.hypot(beforeDeltaX, beforeDeltaY)
        val tapRadiusAfterPx = kotlin.math.hypot(afterDeltaX, afterDeltaY)
        if (tapRadiusBeforePx <= 0.0 || tapRadiusAfterPx <= 0.0) return null

        val tapAngleBeforeRadians = atan2(beforeDeltaY, beforeDeltaX)
        val tapAngleAfterRadians = atan2(afterDeltaY, afterDeltaX)
        val tapAngleDeltaRadians = normalizeSignedAngle(tapAngleAfterRadians - tapAngleBeforeRadians)
        val tapPointDeltaX = tapPointAfter.x - tapPointBefore.x
        val tapPointDeltaY = tapPointAfter.y - tapPointBefore.y
        val tangentUnitX = -sin(tapAngleBeforeRadians)
        val tangentUnitY = kotlin.math.cos(tapAngleBeforeRadians)
        val tapTangentialDeltaPx = tapPointDeltaX * tangentUnitX + tapPointDeltaY * tangentUnitY
        val hasMeaningfulAngularCommand = abs(expectedCueDeltaRadians) > meaningfulAngleThresholdRadians
        val commandValid = !hasMeaningfulAngularCommand || (
            abs(tapAngleDeltaRadians) >= minimumTapAngleDeltaRadians &&
                abs(tapTangentialDeltaPx) >= minimumTangentialMovePx
            )
        return AngularTapCommand(
            tapAngleBeforeRadians = tapAngleBeforeRadians,
            tapAngleAfterRadians = tapAngleAfterRadians,
            tapAngleDeltaRadians = tapAngleDeltaRadians,
            tapRadiusBeforePx = tapRadiusBeforePx,
            tapRadiusAfterPx = tapRadiusAfterPx,
            tapRadialDeltaPx = tapRadiusAfterPx - tapRadiusBeforePx,
            tapTangentialDeltaPx = tapTangentialDeltaPx,
            expectedCueDeltaRadians = expectedCueDeltaRadians,
            tapPointBefore = tapPointBefore,
            tapPointAfter = tapPointAfter,
            commandValid = commandValid,
        )
    }

    fun assessCueResponse(
        expectedCueDeltaRadians: Double,
        observedCueDeltaRadians: Double,
        cueAngleNoiseMarginRadians: Double,
    ): CueResponseAssessment? {
        if (!expectedCueDeltaRadians.isFinite() || !observedCueDeltaRadians.isFinite() ||
            !cueAngleNoiseMarginRadians.isFinite() || cueAngleNoiseMarginRadians < 0.0
        ) {
            return null
        }
        val cueDirectionChanged = abs(observedCueDeltaRadians) > cueAngleNoiseMarginRadians
        val cueDirectionMovedExpected =
            abs(expectedCueDeltaRadians) <= cueAngleNoiseMarginRadians ||
                observedCueDeltaRadians * expectedCueDeltaRadians > 0.0
        val cueResponseRatio = expectedCueDeltaRadians.takeIf { abs(it) > 1e-9 }
            ?.let { observedCueDeltaRadians / it }
        val cueDirectionOvershot = cueDirectionMovedExpected &&
            abs(expectedCueDeltaRadians) > cueAngleNoiseMarginRadians &&
            abs(observedCueDeltaRadians) > abs(expectedCueDeltaRadians) + cueAngleNoiseMarginRadians
        val response = when {
            !cueDirectionChanged -> Response.NO_RESPONSE
            !cueDirectionMovedExpected -> Response.REVERSED
            cueDirectionOvershot -> Response.OVERSHOT
            else -> Response.ACCEPTED
        }
        return CueResponseAssessment(
            response = response,
            expectedCueDeltaRadians = expectedCueDeltaRadians,
            observedCueDeltaRadians = observedCueDeltaRadians,
            cueResponseRatio = cueResponseRatio,
            cueDirectionChanged = cueDirectionChanged,
            cueDirectionMovedExpected = cueDirectionMovedExpected,
            cueDirectionOvershot = cueDirectionOvershot,
        )
    }

    fun chooseTapDistance(
        cueToGhostDistancePx: Double,
        ballRadiusPx: Double,
        minimumOutsideCueDistancePx: Double,
        maximumClickDistancePx: Double,
        requestedBackoffRadiusMultiplier: Double,
        minimumBackoffRadiusMultiplier: Double,
        maximumBackoffRadiusMultiplier: Double,
    ): TapDistance? {
        if (!cueToGhostDistancePx.isFinite() || !ballRadiusPx.isFinite() ||
            !minimumOutsideCueDistancePx.isFinite() || !maximumClickDistancePx.isFinite() ||
            cueToGhostDistancePx <= 0.0 || ballRadiusPx <= 0.0
        ) {
            return null
        }
        val minimumBackoffPx = ballRadiusPx * minimumBackoffRadiusMultiplier
        val requestedBackoffPx = (ballRadiusPx * requestedBackoffRadiusMultiplier)
            .coerceIn(minimumBackoffPx, ballRadiusPx * maximumBackoffRadiusMultiplier)
        val maximumSafeClickDistance = min(
            maximumClickDistancePx,
            cueToGhostDistancePx - minimumBackoffPx,
        )
        if (maximumSafeClickDistance < minimumOutsideCueDistancePx) return null

        val distanceFromCuePx = (cueToGhostDistancePx - requestedBackoffPx)
            .coerceIn(minimumOutsideCueDistancePx, maximumSafeClickDistance)
        return TapDistance(
            distanceFromCuePx = distanceFromCuePx,
            backoffFromGhostPx = cueToGhostDistancePx - distanceFromCuePx,
        )
    }

    fun adaptBackoffRadiusMultiplier(
        current: Double,
        response: Response,
        step: Double,
        minimum: Double,
        maximum: Double,
    ): Double = when (response) {
        Response.ACCEPTED -> current
        Response.NO_RESPONSE -> current - step
        Response.REVERSED -> current
        Response.OVERSHOT -> current + step
    }.coerceIn(minimum, maximum)

    private fun normalizeSignedAngle(angleRadians: Double): Double {
        var normalized = angleRadians
        val fullTurn = Math.PI * 2.0
        while (normalized <= -Math.PI) normalized += fullTurn
        while (normalized > Math.PI) normalized -= fullTurn
        return normalized
    }
}
