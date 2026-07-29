package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object TrainingGhostTapMath {
    data class Point(
        val x: Double,
        val y: Double,
    )

    fun calibratedTapPoint(
        cueBall: Point,
        physicalGhostBall: Point,
        angularLeadDegrees: Double,
        radialLeadPixels: Double,
        maxAbsoluteLeadDegrees: Double,
        maxAbsoluteRadialLeadPixels: Double,
    ): Point? {
        if (!cueBall.x.isFinite() || !cueBall.y.isFinite()) return null
        if (!physicalGhostBall.x.isFinite() || !physicalGhostBall.y.isFinite()) return null
        if (!angularLeadDegrees.isFinite() || !radialLeadPixels.isFinite()) return null
        if (!maxAbsoluteLeadDegrees.isFinite() || !maxAbsoluteRadialLeadPixels.isFinite()) return null
        if (maxAbsoluteLeadDegrees < 0.0 || maxAbsoluteRadialLeadPixels < 0.0) return null

        val deltaX = physicalGhostBall.x - cueBall.x
        val deltaY = physicalGhostBall.y - cueBall.y
        val distance = sqrt(deltaX * deltaX + deltaY * deltaY)
        if (distance <= 1e-6) return null

        val boundedLeadRadians = Math.toRadians(
            angularLeadDegrees.coerceIn(-maxAbsoluteLeadDegrees, maxAbsoluteLeadDegrees),
        )
        val calibratedDistance = (distance + radialLeadPixels.coerceIn(
            -maxAbsoluteRadialLeadPixels,
            maxAbsoluteRadialLeadPixels,
        )).coerceAtLeast(1.0)
        val angle = atan2(deltaY, deltaX) + boundedLeadRadians
        return Point(
            x = cueBall.x + cos(angle) * calibratedDistance,
            y = cueBall.y + sin(angle) * calibratedDistance,
        )
    }
}
