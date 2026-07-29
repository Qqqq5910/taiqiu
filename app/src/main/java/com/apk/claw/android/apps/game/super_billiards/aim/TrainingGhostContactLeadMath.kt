package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object TrainingGhostContactLeadMath {
    data class Point(
        val x: Double,
        val y: Double,
    )

    fun adjustedGhostBall(
        targetBall: Point,
        physicalGhostBall: Point,
        targetDirectionLeadDegrees: Double,
        maxAbsoluteLeadDegrees: Double,
    ): Point? {
        if (!targetBall.x.isFinite() || !targetBall.y.isFinite()) return null
        if (!physicalGhostBall.x.isFinite() || !physicalGhostBall.y.isFinite()) return null
        if (!targetDirectionLeadDegrees.isFinite() || !maxAbsoluteLeadDegrees.isFinite()) return null
        if (maxAbsoluteLeadDegrees < 0.0) return null

        val deltaX = physicalGhostBall.x - targetBall.x
        val deltaY = physicalGhostBall.y - targetBall.y
        val collisionRadius = sqrt(deltaX * deltaX + deltaY * deltaY)
        if (collisionRadius <= 1e-6) return null

        val angle = atan2(deltaY, deltaX) + Math.toRadians(
            targetDirectionLeadDegrees.coerceIn(-maxAbsoluteLeadDegrees, maxAbsoluteLeadDegrees),
        )
        return Point(
            x = targetBall.x + cos(angle) * collisionRadius,
            y = targetBall.y + sin(angle) * collisionRadius,
        )
    }
}
