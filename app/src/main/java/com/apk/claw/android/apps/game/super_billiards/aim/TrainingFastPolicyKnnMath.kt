package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs
import kotlin.math.sqrt

object TrainingFastPolicyKnnMath {
    data class Record(
        val output: Double,
        val features: Map<String, Double>,
        val sampleWeight: Double = 1.0,
    )

    data class Neighbor(
        val output: Double,
        val distance: Double,
        val weight: Double,
    )

    data class Prediction(
        val value: Double,
        val neighborCount: Int,
        val nearestDistance: Double,
        val neighbors: List<Neighbor>,
    )

    fun predict(
        query: Map<String, Double>,
        records: List<Record>,
        featureWeights: Map<String, Double>,
        angularFeatures: Set<String> = emptySet(),
        k: Int = 5,
    ): Prediction? {
        if (query.isEmpty() || records.isEmpty() || featureWeights.isEmpty() || k <= 0) return null
        val requiredFeatures = featureWeights.keys
        if (!requiredFeatures.all(query::containsKey)) return null
        val distances = records.mapNotNull { record ->
            if (!requiredFeatures.all(record.features::containsKey)) return@mapNotNull null
            var weightedSquaredDistance = 0.0
            var totalFeatureWeight = 0.0
            for ((feature, configuredWeight) in featureWeights) {
                val featureWeight = configuredWeight.coerceAtLeast(0.0)
                if (featureWeight == 0.0) continue
                val difference = if (feature in angularFeatures) {
                    circularDifferenceDeg(query.getValue(feature), record.features.getValue(feature)) / 180.0
                } else {
                    query.getValue(feature) - record.features.getValue(feature)
                }
                weightedSquaredDistance += featureWeight * difference * difference
                totalFeatureWeight += featureWeight
            }
            if (totalFeatureWeight <= 0.0) return@mapNotNull null
            record to sqrt(weightedSquaredDistance / totalFeatureWeight)
        }.sortedBy { it.second }.take(k)
        if (distances.isEmpty()) return null

        val exactMatches = distances.filter { it.second <= 1e-9 }
        val selected = if (exactMatches.isNotEmpty()) exactMatches else distances
        val neighbors = selected.map { (record, distance) ->
            val distanceWeight = if (distance <= 1e-9) 1.0 else 1.0 / (distance + 1e-4)
            Neighbor(
                output = record.output,
                distance = distance,
                weight = distanceWeight * record.sampleWeight.coerceAtLeast(0.05),
            )
        }
        val totalWeight = neighbors.sumOf { it.weight }
        if (totalWeight <= 0.0) return null
        return Prediction(
            value = neighbors.sumOf { it.output * it.weight } / totalWeight,
            neighborCount = neighbors.size,
            nearestDistance = neighbors.minOf { it.distance },
            neighbors = neighbors,
        )
    }

    private fun circularDifferenceDeg(first: Double, second: Double): Double {
        var difference = (first - second) % 360.0
        if (difference > 180.0) difference -= 360.0
        if (difference < -180.0) difference += 360.0
        return abs(difference)
    }
}
