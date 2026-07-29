package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.max

object TrainingPowerSelectionMath {
    data class KnnPrediction(
        val power: Double,
        val nearestDistance: Double,
    )

    data class Selection(
        val power: Double,
        val source: String,
        val usesKnnPrediction: Boolean,
        val knnRejectedOutOfDistribution: Boolean,
        val fallbackReason: String?,
        val longRoutePowerFloorApplied: Boolean,
    )

    fun select(
        knnPrediction: KnnPrediction?,
        geometryPower: Double,
        totalRouteDistanceNorm: Double,
        maxKnnNearestDistance: Double,
        longRouteTotalDistanceNorm: Double,
        longRouteMinimumPower: Double,
        fixedPower: Double? = null,
    ): Selection {
        fixedPower?.let { power ->
            return Selection(
                power = power,
                source = "training_fixed_power",
                usesKnnPrediction = false,
                knnRejectedOutOfDistribution = false,
                fallbackReason = "manual_fixed_training_power",
                longRoutePowerFloorApplied = false,
            )
        }
        val longRoutePowerFloorApplied = totalRouteDistanceNorm >= longRouteTotalDistanceNorm &&
            geometryPower < longRouteMinimumPower
        val fallbackPower = if (longRoutePowerFloorApplied) {
            max(geometryPower, longRouteMinimumPower)
        } else {
            geometryPower
        }
        val usesKnnPrediction = knnPrediction != null &&
            knnPrediction.nearestDistance <= maxKnnNearestDistance
        if (usesKnnPrediction) {
            val knnPower = knnPrediction!!.power
            val knnLongRoutePowerFloorApplied = totalRouteDistanceNorm >= longRouteTotalDistanceNorm &&
                knnPower < longRouteMinimumPower
            return Selection(
                power = if (knnLongRoutePowerFloorApplied) max(knnPower, longRouteMinimumPower) else knnPower,
                source = if (knnLongRoutePowerFloorApplied) {
                    "training_targeted_power_knn_long_route_floor"
                } else {
                    "training_targeted_power_knn"
                },
                usesKnnPrediction = true,
                knnRejectedOutOfDistribution = false,
                fallbackReason = if (knnLongRoutePowerFloorApplied) "long_route_power_floor" else null,
                longRoutePowerFloorApplied = knnLongRoutePowerFloorApplied,
            )
        }
        val knnRejectedOutOfDistribution = knnPrediction != null
        return Selection(
            power = fallbackPower,
            source = when {
                longRoutePowerFloorApplied -> "geometry_heuristic_long_route_floor"
                knnRejectedOutOfDistribution -> "geometry_heuristic_out_of_distribution"
                else -> "geometry_heuristic"
            },
            usesKnnPrediction = false,
            knnRejectedOutOfDistribution = knnRejectedOutOfDistribution,
            fallbackReason = when {
                knnRejectedOutOfDistribution && longRoutePowerFloorApplied -> "knn_out_of_distribution_long_route_floor"
                knnRejectedOutOfDistribution -> "knn_out_of_distribution"
                longRoutePowerFloorApplied -> "long_route_power_floor"
                else -> "knn_unavailable"
            },
            longRoutePowerFloorApplied = longRoutePowerFloorApplied,
        )
    }
}
