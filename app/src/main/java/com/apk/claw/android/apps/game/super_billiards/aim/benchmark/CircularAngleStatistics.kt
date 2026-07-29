package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.AngleMath
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

object CircularAngleStatistics {
    fun medianDeg(anglesDeg: List<Double>): Double {
        require(anglesDeg.isNotEmpty()) { "anglesDeg must not be empty" }
        require(anglesDeg.all { it.isFiniteAngle() }) { "anglesDeg must be finite" }

        val normalizedAngles = anglesDeg.map(AngleMath::normalizeDeg)

        return normalizedAngles.minByOrNull { candidate ->
            normalizedAngles.sumOf { angle ->
                abs(
                    AngleMath.differenceDeg(
                        targetDeg = angle,
                        currentDeg = candidate,
                    ),
                )
            }
        } ?: error("anglesDeg must not be empty")
    }

    fun residualsDeg(
        anglesDeg: List<Double>,
        centerDeg: Double,
    ): List<Double> {
        require(anglesDeg.all { it.isFiniteAngle() }) { "anglesDeg must be finite" }
        require(centerDeg.isFiniteAngle()) { "centerDeg must be finite" }

        val normalizedCenter = AngleMath.normalizeDeg(centerDeg)

        return anglesDeg.map { angle ->
            AngleMath.differenceDeg(
                targetDeg = AngleMath.normalizeDeg(angle),
                currentDeg = normalizedCenter,
            )
        }
    }

    fun standardDeviationDeg(anglesDeg: List<Double>): Double {
        require(anglesDeg.isNotEmpty()) { "anglesDeg must not be empty" }

        val centerDeg = medianDeg(anglesDeg)
        val residuals = residualsDeg(
            anglesDeg = anglesDeg,
            centerDeg = centerDeg,
        )
        val mean = residuals.average()
        val variance = residuals.sumOf { residual ->
            val diff = residual - mean
            diff * diff
        } / residuals.size

        return sqrt(variance)
    }

    fun percentile95AbsoluteDeviationDeg(anglesDeg: List<Double>): Double {
        require(anglesDeg.isNotEmpty()) { "anglesDeg must not be empty" }

        val centerDeg = medianDeg(anglesDeg)
        val deviations = residualsDeg(
            anglesDeg = anglesDeg,
            centerDeg = centerDeg,
        ).map(::abs)

        return nearestRankPercentile(
            values = deviations,
            percentile = 0.95,
        )
    }

    fun maxConsecutiveJumpDeg(anglesDeg: List<Double>): Double {
        require(anglesDeg.all { it.isFiniteAngle() }) { "anglesDeg must be finite" }
        if (anglesDeg.size < 2) return 0.0

        return anglesDeg
            .zipWithNext()
            .maxOf { (beforeDeg, afterDeg) ->
                abs(
                    AngleMath.transitionDeltaDeg(
                        beforeDeg = beforeDeg,
                        afterDeg = afterDeg,
                    ),
                )
            }
    }

    fun nearestRankPercentile(
        values: List<Double>,
        percentile: Double,
    ): Double {
        require(values.isNotEmpty()) { "values must not be empty" }
        require(percentile in 0.0..1.0) { "percentile must be in [0, 1]" }
        require(values.all { it.isFiniteAngle() }) { "values must be finite" }

        val sortedValues = values.sorted()
        val index = ceil(percentile * sortedValues.size)
            .toInt()
            .minus(1)
            .coerceIn(sortedValues.indices)

        return sortedValues[index]
    }

    fun medianValue(values: List<Double>): Double {
        require(values.isNotEmpty()) { "values must not be empty" }
        require(values.all { it.isFiniteAngle() }) { "values must be finite" }

        val sortedValues = values.sorted()
        val middleIndex = sortedValues.size / 2

        return if (sortedValues.size % 2 == 1) {
            sortedValues[middleIndex]
        } else {
            (sortedValues[middleIndex - 1] + sortedValues[middleIndex]) / 2.0
        }
    }

    private fun Double.isFiniteAngle(): Boolean = !isNaN() && !isInfinite()
}
