package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object ObservedImpactGeometryMath {
    data class Point(val x: Double, val y: Double)

    data class ImpactGeometry(
        val observedGhostBall: Point,
        val targetDirectionRadians: Double,
        val impactDistanceAlongCueRay: Double,
        val cueLineDistanceToTargetPx: Double,
    )

    fun deriveImpactGeometry(
        cueBall: Point,
        targetBall: Point,
        observedCueGuideAngleRadians: Double,
        ballRadius: Double,
    ): ImpactGeometry? {
        if (!ballRadius.isFinite() || ballRadius <= 0.0) return null

        val unitX = cos(observedCueGuideAngleRadians)
        val unitY = sin(observedCueGuideAngleRadians)
        val relativeX = cueBall.x - targetBall.x
        val relativeY = cueBall.y - targetBall.y
        val collisionDistance = ballRadius * 2.0
        val quadraticB = 2.0 * (relativeX * unitX + relativeY * unitY)
        val quadraticC = relativeX * relativeX + relativeY * relativeY - collisionDistance * collisionDistance
        val discriminant = quadraticB * quadraticB - 4.0 * quadraticC
        if (discriminant < 0.0) return null

        val rootDistance = sqrt(discriminant)
        val firstIntersection = (-quadraticB - rootDistance) / 2.0
        val secondIntersection = (-quadraticB + rootDistance) / 2.0
        val impactDistance = listOf(firstIntersection, secondIntersection)
            .filter { it > 0.0 }
            .minOrNull()
            ?: return null
        val observedGhostBall = Point(
            x = cueBall.x + unitX * impactDistance,
            y = cueBall.y + unitY * impactDistance,
        )
        val targetDirectionRadians = atan2(
            targetBall.y - observedGhostBall.y,
            targetBall.x - observedGhostBall.x,
        )
        val cueLineDistanceToTargetPx = abs(relativeX * unitY - relativeY * unitX)
        return ImpactGeometry(
            observedGhostBall = observedGhostBall,
            targetDirectionRadians = normalizeSignedAngle(targetDirectionRadians),
            impactDistanceAlongCueRay = impactDistance,
            cueLineDistanceToTargetPx = cueLineDistanceToTargetPx,
        )
    }

    fun angularDistanceDegrees(firstAngleRadians: Double, secondAngleRadians: Double): Double =
        Math.toDegrees(angularDistanceRadians(firstAngleRadians, secondAngleRadians))

    fun angularDistanceRadians(firstAngleRadians: Double, secondAngleRadians: Double): Double =
        abs(normalizeSignedAngle(firstAngleRadians - secondAngleRadians))

    fun isDirectionStable(
        firstDirectionRadians: Double,
        secondDirectionRadians: Double,
        maxAngleDeltaDegrees: Double,
    ): Boolean = angularDistanceDegrees(firstDirectionRadians, secondDirectionRadians) <= maxAngleDeltaDegrees

    private fun normalizeSignedAngle(angleRadians: Double): Double {
        var normalized = angleRadians
        while (normalized <= -PI) normalized += 2.0 * PI
        while (normalized > PI) normalized -= 2.0 * PI
        return normalized
    }
}
