package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingPowerSelectionMathTest {
    @Test
    fun fixedTrainingPowerOverridesKnnAndGeometry() {
        val selection = TrainingPowerSelectionMath.select(
            knnPrediction = TrainingPowerSelectionMath.KnnPrediction(
                power = 0.758,
                nearestDistance = 0.014,
            ),
            geometryPower = 0.82,
            totalRouteDistanceNorm = 0.895,
            maxKnnNearestDistance = 0.20,
            longRouteTotalDistanceNorm = 0.50,
            longRouteMinimumPower = 0.78,
            fixedPower = 0.40,
        )

        assertEquals(0.40, selection.power, 1e-6)
        assertEquals("training_fixed_power", selection.source)
        assertFalse(selection.usesKnnPrediction)
        assertFalse(selection.knnRejectedOutOfDistribution)
        assertFalse(selection.longRoutePowerFloorApplied)
        assertEquals("manual_fixed_training_power", selection.fallbackReason)
    }

    @Test
    fun outOfDistributionLongRouteUsesConservativeGeometryFloor() {
        val selection = TrainingPowerSelectionMath.select(
            knnPrediction = TrainingPowerSelectionMath.KnnPrediction(
                power = 0.675,
                nearestDistance = 0.732,
            ),
            geometryPower = 0.74,
            totalRouteDistanceNorm = 0.895,
            maxKnnNearestDistance = 0.20,
            longRouteTotalDistanceNorm = 0.50,
            longRouteMinimumPower = 0.78,
        )

        assertEquals(0.78, selection.power, 1e-6)
        assertEquals("geometry_heuristic_long_route_floor", selection.source)
        assertFalse(selection.usesKnnPrediction)
        assertTrue(selection.knnRejectedOutOfDistribution)
        assertTrue(selection.longRoutePowerFloorApplied)
        assertEquals("knn_out_of_distribution_long_route_floor", selection.fallbackReason)
    }

    @Test
    fun nearbyTrainingSampleKeepsKnnPower() {
        val selection = TrainingPowerSelectionMath.select(
            knnPrediction = TrainingPowerSelectionMath.KnnPrediction(
                power = 0.758,
                nearestDistance = 0.014,
            ),
            geometryPower = 0.74,
            totalRouteDistanceNorm = 0.48,
            maxKnnNearestDistance = 0.20,
            longRouteTotalDistanceNorm = 0.50,
            longRouteMinimumPower = 0.78,
        )

        assertEquals(0.758, selection.power, 1e-6)
        assertEquals("training_targeted_power_knn", selection.source)
        assertTrue(selection.usesKnnPrediction)
        assertFalse(selection.knnRejectedOutOfDistribution)
        assertFalse(selection.longRoutePowerFloorApplied)
    }

    @Test
    fun nearbyKnnLongRouteStillUsesTrainingPowerFloor() {
        val selection = TrainingPowerSelectionMath.select(
            knnPrediction = TrainingPowerSelectionMath.KnnPrediction(
                power = 0.766,
                nearestDistance = 0.084,
            ),
            geometryPower = 0.70,
            totalRouteDistanceNorm = 0.563,
            maxKnnNearestDistance = 0.20,
            longRouteTotalDistanceNorm = 0.50,
            longRouteMinimumPower = 0.88,
        )

        assertEquals(0.88, selection.power, 1e-6)
        assertEquals("training_targeted_power_knn_long_route_floor", selection.source)
        assertTrue(selection.usesKnnPrediction)
        assertFalse(selection.knnRejectedOutOfDistribution)
        assertTrue(selection.longRoutePowerFloorApplied)
        assertEquals("long_route_power_floor", selection.fallbackReason)
    }
}
