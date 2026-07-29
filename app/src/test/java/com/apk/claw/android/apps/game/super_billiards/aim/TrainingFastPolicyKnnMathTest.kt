package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrainingFastPolicyKnnMathTest {
    @Test
    fun nearbyScratchGeometrySelectsLowerTeacherPower() {
        val prediction = TrainingFastPolicyKnnMath.predict(
            query = mapOf(
                "cut_angle_deg" to 5.0,
                "cue_ghost_distance_norm" to 0.33,
                "target_pocket_distance_norm" to 0.18,
            ),
            records = listOf(
                TrainingFastPolicyKnnMath.Record(
                    output = 0.45,
                    features = mapOf(
                        "cut_angle_deg" to 5.4,
                        "cue_ghost_distance_norm" to 0.328,
                        "target_pocket_distance_norm" to 0.184,
                    ),
                ),
                TrainingFastPolicyKnnMath.Record(
                    output = 0.78,
                    features = mapOf(
                        "cut_angle_deg" to 38.0,
                        "cue_ghost_distance_norm" to 0.62,
                        "target_pocket_distance_norm" to 0.48,
                    ),
                ),
            ),
            featureWeights = mapOf(
                "cut_angle_deg" to 1.0,
                "cue_ghost_distance_norm" to 1.0,
                "target_pocket_distance_norm" to 1.0,
            ),
            angularFeatures = setOf("cut_angle_deg"),
            k = 1,
        )

        assertNotNull(prediction)
        assertEquals(0.45, prediction!!.value, 1e-6)
    }

    @Test
    fun circularAnglesTreatPositiveAndNegativeBoundaryAsNeighbors() {
        val prediction = TrainingFastPolicyKnnMath.predict(
            query = mapOf("signed_cut_angle_deg" to -179.0),
            records = listOf(
                TrainingFastPolicyKnnMath.Record(0.6, mapOf("signed_cut_angle_deg" to 179.0)),
                TrainingFastPolicyKnnMath.Record(0.8, mapOf("signed_cut_angle_deg" to 90.0)),
            ),
            featureWeights = mapOf("signed_cut_angle_deg" to 1.0),
            angularFeatures = setOf("signed_cut_angle_deg"),
            k = 1,
        )

        assertNotNull(prediction)
        assertEquals(0.6, prediction!!.value, 1e-6)
    }

    @Test
    fun recordsMissingRequiredFeaturesAreIgnored() {
        val prediction = TrainingFastPolicyKnnMath.predict(
            query = mapOf("cut_angle_deg" to 10.0, "distance" to 0.3),
            records = listOf(
                TrainingFastPolicyKnnMath.Record(0.7, mapOf("cut_angle_deg" to 10.0)),
            ),
            featureWeights = mapOf("cut_angle_deg" to 1.0, "distance" to 1.0),
        )

        assertNull(prediction)
    }
}
