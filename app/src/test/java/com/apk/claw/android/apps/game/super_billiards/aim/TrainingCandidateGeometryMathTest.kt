package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingCandidateGeometryMathTest {
    @Test
    fun historical3199DegreeCandidateReachesPredictionValidation() {
        val review = review(
            cueBall = point(853.0, 584.0),
            targetBall = point(704.0, 805.0),
            safePocket = point(531.0, 898.0),
            ballRadius = 18.70791184971098,
        )

        assertEquals(31.9939, review.cutAngleDeg, 0.10)
        assertNull(TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun historical3864DegreeCandidateReachesPredictionValidationWhenPathIsClear() {
        val review = review(
            cueBall = point(1579.0, 862.0),
            targetBall = point(1542.0, 652.0),
            safePocket = point(1193.0, 270.0),
            ballRadius = 18.70791184971098,
        )

        assertEquals(38.6429, review.cutAngleDeg, 0.15)
        assertNull(TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun forward8045DegreeSmokeCandidateRemainsPhysicallyForwardButIsTooThinForSingleTap() {
        val review = review(
            cueBall = point(1134.0, 418.0),
            targetBall = point(1333.0, 593.0),
            safePocket = point(1193.0, 900.0),
            ballRadius = 18.71,
        )

        assertEquals(80.45, review.cutAngleDeg, 1.0)
        assertTrue(review.pocketApproachValid)
        assertNull(TrainingCandidateGeometryMath.hardRejectReason(review))
        assertFalse(review.cueContact.robustForSingleTap)
        assertTrue(
            TrainingCandidateGeometryMath.singleTapGhostBallRejectReason(review)
                ?.startsWith("cue_contact_margin_too_small") == true,
        )
    }

    @Test
    fun observed826DegreeMissIsRejectedBeforeSingleGhostTapShot() {
        val review = review(
            cueBall = point(1735.0, 599.0),
            targetBall = point(1859.0, 534.0),
            safePocket = point(1859.0, 239.0),
            ballRadius = 24.476184670038535,
        )

        assertEquals(82.63, review.cutAngleDeg, 0.15)
        assertTrue(review.cueContact.contactMarginPx < review.cueContact.requiredContactMarginPx)
        assertEquals(
            "cue_contact_margin_too_small",
            TrainingCandidateGeometryMath.singleTapGhostBallRejectReason(review)
                ?.substringBefore(" "),
        )
    }

    @Test
    fun directSingleTapShotHasGenerousContactMargin() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(500.0, 100.0),
            ballRadius = 10.0,
        )

        assertTrue(review.cueContact.robustForSingleTap)
        assertNull(TrainingCandidateGeometryMath.singleTapGhostBallRejectReason(review))
    }

    @Test
    fun actualCuePathCollisionRemainsHardRejected() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(500.0, 100.0),
            ballRadius = 10.0,
            obstacles = listOf(obstacle("blocking_ball", 200.0, 119.0)),
        )

        assertTrue(review.cuePath.blocked)
        assertEquals(19.0, review.cuePath.pathClearancePx!!, 1e-6)
        assertEquals(20.0, review.cuePath.blockingThresholdPx, 1e-6)
        assertEquals(-1.0, review.cuePath.clearanceMarginPx!!, 1e-6)
        assertEquals("cue_path_blocked", TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun obstacleNearButOutsidePhysicalCorridorDoesNotBlock() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(500.0, 100.0),
            ballRadius = 10.0,
            obstacles = listOf(obstacle("near_ball", 200.0, 120.5)),
        )

        assertFalse(review.cuePath.blocked)
        assertEquals(0.5, review.cuePath.clearanceMarginPx!!, 1e-6)
        assertNull(TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun actualTargetPathCollisionRemainsHardRejected() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(500.0, 100.0),
            ballRadius = 10.0,
            obstacles = listOf(obstacle("blocking_ball", 400.0, 100.0)),
        )

        assertFalse(review.cuePath.blocked)
        assertTrue(review.targetPath.blocked)
        assertEquals("target_path_blocked", TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun ghostPointOutsideTableRemainsHardRejected() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(10.0, 100.0),
            safePocket = point(200.0, 100.0),
            ballRadius = 10.0,
        )

        assertFalse(review.ghostBallInsideTable)
        assertEquals("ghost_point_outside_table", TrainingCandidateGeometryMath.hardRejectReason(review))
    }

    @Test
    fun lowScoresAndBadPolicyOnlyBecomeSoftRankingFactors() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(900.0, 100.0),
            ballRadius = 10.0,
        )
        val gate = TrainingCandidateGeometryMath.gateForPredictionValidation(
            review = review,
            rankingSignals = TrainingCandidateGeometryMath.RankingSignals(
                localScore = 0.01,
                rankScore = 0.02,
                policyLabel = "bad",
                policyConfidence = 1.0,
            ),
            minScreenPx = 1000.0,
            legacyMaxCutAngleDeg = 26.0,
            legacyMaxTargetToPocketNorm = 0.50,
            legacyMinLocalScore = 0.48,
            legacyMinRankScore = 0.48,
        )

        assertTrue(gate.predictionValidationEligible)
        assertNull(gate.hardRejectReason)
        assertTrue("low_local_score" in gate.softRankingFactors)
        assertTrue("low_rank_score" in gate.softRankingFactors)
        assertTrue("policy_bad" in gate.softRankingFactors)
        assertTrue("long_target_to_pocket_distance" in gate.softRankingFactors)
    }

    @Test
    fun rankedModeKeepsLegacyGeometryRejection() {
        val review = review(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 100.0),
            safePocket = point(500.0, 100.0),
            ballRadius = 10.0,
        )
        val legacyReason = "cut_angle_too_large cutAngleDeg=38.64 max=26.0"

        assertEquals(
            legacyReason,
            TrainingCandidateGeometryMath.selectModeSpecificHardRejectReason(
                gameMode = "8_ball_ranked",
                legacyHardRejectReason = legacyReason,
                trainingReview = review,
            ),
        )
        assertNull(
            TrainingCandidateGeometryMath.selectModeSpecificHardRejectReason(
                gameMode = "8_ball_training_arena",
                legacyHardRejectReason = legacyReason,
                trainingReview = review,
            ),
        )
    }

    @Test
    fun allPhysicallyInvalidCandidatesUseExistingFullPowerFallback() {
        assertTrue(
            TrainingCandidateGeometryMath.shouldKeepCurrentDirectionFullPower(
                generatedCandidateCount = 6,
                predictionValidationEligibleCount = 0,
            ),
        )
        assertFalse(
            TrainingCandidateGeometryMath.shouldKeepCurrentDirectionFullPower(
                generatedCandidateCount = 6,
                predictionValidationEligibleCount = 1,
            ),
        )
    }

    @Test
    fun robustRadiusUsesStableTargetMedianInsteadOfCueOutlier() {
        val radius = TrainingCandidateGeometryMath.robustBallRadius(
            detectedRadii = listOf(18.71, 19.49, 20.27, 21.05, 42.09),
            fallbackRadius = 42.09,
            minRadius = 8.0,
            maxRadius = 45.0,
        )

        assertEquals(20.27, radius, 1e-6)
    }

    @Test
    fun singleTargetTrainingConservativelyFusesComparableCueRadiusWhenTargetIsFragmented() {
        val radius = TrainingCandidateGeometryMath.singleTargetTrainingBallRadius(
            targetRadius = 18.71,
            cueRadius = 23.38,
            minRadius = 8.0,
            maxRadius = 45.0,
        )

        assertEquals(20.3445, radius, 1e-6)
    }

    @Test
    fun singleTargetTrainingFusesCueCoreWithComparableOversizedTargetBlob() {
        val radius = TrainingCandidateGeometryMath.singleTargetTrainingBallRadius(
            targetRadius = 28.061867774566473,
            cueRadius = 18.70791184971098,
            minRadius = 8.0,
            maxRadius = 45.0,
        )

        assertEquals(23.384889812138727, radius, 1e-6)
    }

    @Test
    fun singleTargetTrainingRejectsAnOversizedCueOutlier() {
        val radius = TrainingCandidateGeometryMath.singleTargetTrainingBallRadius(
            targetRadius = 20.27,
            cueRadius = 42.09,
            minRadius = 8.0,
            maxRadius = 45.0,
        )

        assertEquals(20.27, radius, 1e-6)
    }

    private fun review(
        cueBall: TrainingCandidateGeometryMath.Point,
        targetBall: TrainingCandidateGeometryMath.Point,
        safePocket: TrainingCandidateGeometryMath.Point,
        ballRadius: Double,
        obstacles: List<TrainingCandidateGeometryMath.Obstacle> = emptyList(),
    ): TrainingCandidateGeometryMath.CandidateReview = TrainingCandidateGeometryMath.evaluate(
        cueBall = cueBall,
        targetBall = targetBall,
        safePocket = safePocket,
        tableBounds = TrainingCandidateGeometryMath.Bounds(0.0, 0.0, 2392.0, 1080.0),
        ballRadius = ballRadius,
        obstacles = obstacles,
    )

    private fun point(x: Double, y: Double) = TrainingCandidateGeometryMath.Point(x, y)

    private fun obstacle(id: String, x: Double, y: Double) =
        TrainingCandidateGeometryMath.Obstacle(id, point(x, y))
}
