package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideAngleObservationTest {
    @Test
    fun validObservationNormalizesResolvedAngle() {
        val observation = GuideAngleObservation.valid(
            frameId = "frame-1",
            timestampMs = 1L,
            rawAngleDeg = 181.0,
            resolvedAngleDeg = 181.0,
            orientationConfidence = 0.95,
            orientationMethod = "cue_ball_origin",
            confidence = 0.9,
        )

        assertEquals(-179.0, observation.resolvedAngleDeg!!, 1e-9)
        assertEquals(GuideAngleStatus.VALID, observation.status)
        assertTrue(observation.orientationResolved)
        assertTrue(observation.usableForTransition)
    }

    @Test
    fun unresolvedOrientationCannotBeValid() {
        assertThrows(IllegalArgumentException::class.java) {
            GuideAngleObservation(
                frameId = "frame-2",
                timestampMs = 2L,
                rawAngleDeg = 30.0,
                resolvedAngleDeg = 30.0,
                orientationResolved = false,
                orientationConfidence = 0.0,
                orientationMethod = null,
                cueBallCenterX = null,
                cueBallCenterY = null,
                lineStartX = null,
                lineStartY = null,
                lineEndX = null,
                lineEndY = null,
                guideLengthPx = null,
                estimatedAngleResolutionDeg = null,
                confidence = 0.8,
                status = GuideAngleStatus.VALID,
            )
        }
    }

    @Test
    fun invalidObservationIsNotUsableForTransition() {
        val observation = GuideAngleObservation.invalid(
            frameId = "frame-3",
            timestampMs = 3L,
            status = GuideAngleStatus.ORIENTATION_UNRESOLVED,
            rawAngleDeg = 45.0,
            confidence = 0.7,
        )

        assertFalse(observation.usableForTransition)
        assertEquals(null, observation.resolvedAngleDeg)
    }

    @Test
    fun confidenceOutsideRangeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            GuideAngleObservation.invalid(
                frameId = "frame-4",
                timestampMs = 4L,
                status = GuideAngleStatus.LINE_NOT_FOUND,
                confidence = 1.1,
            )
        }
    }

    @Test
    fun adapterRejectsUnresolvedLegacyDirection() {
        val observation = LegacyGuideAngleObservationAdapter.adapt(
            frameId = "frame-5",
            timestampMs = 5L,
            legacy = LegacyGuideAngleObservationAdapter.LegacyResult(
                angleDeg = 60.0,
                confidence = 0.8,
                orientationResolved = false,
            ),
        )

        assertEquals(GuideAngleStatus.ORIENTATION_UNRESOLVED, observation.status)
        assertFalse(observation.usableForTransition)
    }

    @Test
    fun adapterCreatesValidObservationFromResolvedLegacyResult() {
        val observation = LegacyGuideAngleObservationAdapter.adapt(
            frameId = "frame-6",
            timestampMs = 6L,
            legacy = LegacyGuideAngleObservationAdapter.LegacyResult(
                angleDeg = 190.0,
                confidence = 0.81,
                cueBallCenterX = 120.0,
                cueBallCenterY = 220.0,
                guideLengthPx = 180.0,
                orientationResolved = true,
                orientationConfidence = 0.82,
            ),
        )

        assertEquals(GuideAngleStatus.VALID, observation.status)
        assertEquals(-170.0, observation.resolvedAngleDeg!!, 1e-9)
        assertEquals("existing_geometry_confirmation", observation.orientationMethod)
        assertTrue(observation.usableForTransition)
    }

    @Test
    fun adapterHonorsExplicitFailureStatus() {
        val observation = LegacyGuideAngleObservationAdapter.adapt(
            frameId = "frame-7",
            timestampMs = 7L,
            legacy = LegacyGuideAngleObservationAdapter.LegacyResult(
                angleDeg = null,
                confidence = 0.2,
                failureStatus = GuideAngleStatus.CUE_BALL_NOT_FOUND,
            ),
        )

        assertEquals(GuideAngleStatus.CUE_BALL_NOT_FOUND, observation.status)
        assertFalse(observation.usableForTransition)
    }
}
