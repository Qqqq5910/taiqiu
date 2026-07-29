package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingGreenTargetRecoveryMathTest {
    @Test
    fun finalFrameGreenBallIsAccepted() {
        val review = TrainingGreenTargetRecoveryMath.reviewComponent(
            areaPx = 115,
            boxWidthPx = 14,
            boxHeightPx = 13,
            fillRatio = 0.632,
            tableHeightPx = 234,
        )

        assertTrue(review.accepted)
        assertNull(review.rejectReason)
        assertEquals(21, review.maxAllowedSidePx)
    }

    @Test
    fun elongatedGreenCueStickIsRejected() {
        val review = TrainingGreenTargetRecoveryMath.reviewComponent(
            areaPx = 188,
            boxWidthPx = 42,
            boxHeightPx = 10,
            fillRatio = 0.448,
            tableHeightPx = 234,
        )

        assertFalse(review.accepted)
        assertEquals("max_side_above_ball_band", review.rejectReason)
    }

    @Test
    fun attachedCueArtifactWithLowFillIsRejected() {
        val review = TrainingGreenTargetRecoveryMath.reviewComponent(
            areaPx = 140,
            boxWidthPx = 20,
            boxHeightPx = 20,
            fillRatio = 0.224,
            tableHeightPx = 234,
        )

        assertFalse(review.accepted)
        assertEquals("fill_below_ball_band", review.rejectReason)
    }

    @Test
    fun narrowGreenFragmentIsRejected() {
        val review = TrainingGreenTargetRecoveryMath.reviewComponent(
            areaPx = 26,
            boxWidthPx = 11,
            boxHeightPx = 6,
            fillRatio = 0.394,
            tableHeightPx = 234,
        )

        assertFalse(review.accepted)
        assertEquals("elongated_green_component", review.rejectReason)
    }

    @Test
    fun blueTrainingTableEnablesRecovery() {
        assertTrue(
            TrainingGreenTargetRecoveryMath.isPredominantlyBlueTable(
                blueFeltPixelCount = 103_154,
                greenOnlyPixelCount = 320,
                tablePixelCount = 111_618,
            ),
        )
    }

    @Test
    fun greenTableDoesNotEnableRecovery() {
        assertFalse(
            TrainingGreenTargetRecoveryMath.isPredominantlyBlueTable(
                blueFeltPixelCount = 8_000,
                greenOnlyPixelCount = 75_000,
                tablePixelCount = 100_000,
            ),
        )
    }

    @Test
    fun overlappingLegacyTargetIsDeduplicated() {
        assertTrue(
            TrainingGreenTargetRecoveryMath.isDuplicateOfExistingBall(
                candidateCenterX = 365.8,
                candidateCenterY = 186.6,
                candidateRadiusPx = 7.0,
                existingCenterX = 369.0,
                existingCenterY = 188.0,
                existingRadiusPx = 6.5,
            ),
        )
        assertFalse(
            TrainingGreenTargetRecoveryMath.isDuplicateOfExistingBall(
                candidateCenterX = 365.8,
                candidateCenterY = 186.6,
                candidateRadiusPx = 7.0,
                existingCenterX = 379.8,
                existingCenterY = 186.6,
                existingRadiusPx = 7.0,
            ),
        )
    }
}
