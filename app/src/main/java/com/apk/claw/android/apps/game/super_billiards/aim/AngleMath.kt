package com.apk.claw.android.apps.game.super_billiards.aim

object AngleMath {
    fun normalizeDeg(angleDeg: Double): Double {
        var value = angleDeg % 360.0

        if (value >= 180.0) {
            value -= 360.0
        }

        if (value < -180.0) {
            value += 360.0
        }

        return value
    }

    fun differenceDeg(
        targetDeg: Double,
        currentDeg: Double,
    ): Double = normalizeDeg(targetDeg - currentDeg)

    fun transitionDeltaDeg(
        beforeDeg: Double,
        afterDeg: Double,
    ): Double = normalizeDeg(afterDeg - beforeDeg)
}
