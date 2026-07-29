package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingArenaTargetStateMathTest {
    @Test
    fun step7PredictionArtifactIsExcludedFromStableTargets() {
        val targets = listOf(
            target("real_1", 1483.0, 690.0, 20.27),
            target("real_2", 1383.0, 815.0, 19.49),
            target("real_3", 822.0, 378.0, 21.05),
            target("real_4", 1411.0, 387.0, 20.27),
            target("real_5", 1548.0, 621.0, 18.71),
            target("real_6", 909.0, 768.0, 20.27),
            target("real_7", 1143.0, 593.0, 17.15),
            target("real_8", 990.0, 730.0, 20.27),
            target("guide_fragment_1", 1769.0, 371.0, 11.20, aspect = 2.0),
            target("guide_fragment_2", 1623.0, 440.0, 12.40, aspect = 2.1),
            target("step7_false_target", 1582.0, 459.0, 14.030933887283236),
            target("guide_fragment_3", 1346.0, 568.0, 10.80, aspect = 2.2),
            target("guide_fragment_4", 1305.0, 587.0, 9.90, aspect = 2.2),
            target("guide_fragment_5", 1265.0, 606.0, 10.20, aspect = 2.1),
            target("guide_fragment_6", 1184.0, 643.0, 9.70, aspect = 2.0),
            target("guide_fragment_7", 1068.0, 696.0, 10.50, aspect = 2.1),
            target("guide_fragment_8", 962.0, 743.0, 9.60, aspect = 2.0),
        )

        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 17,
            hudTargetCount = 8,
            targets = targets,
        )

        assertEquals(8, review.stableTargetIds.size)
        assertFalse(review.rawTargetSetExecutable)
        assertTrue(review.stableTargetCountCloseToHud)
        assertFalse("step7_false_target" in review.stableTargetIds)
        assertEquals(
            "radius_below_stable_band",
            review.rejectedTargets.single { it.id == "step7_false_target" }.reason,
        )
    }

    @Test
    fun staleFalseLockResetsImmediatelyWithoutStableMatch() {
        val review = TrainingArenaTargetStateMath.reviewLockedTarget(
            lockedCenter = point(1582.0, 459.0),
            stableTargets = listOf(target("real", 1143.0, 593.0, 20.27)),
            matchTolerancePx = 40.0,
        )

        assertEquals("locked_target_not_found", review.status)
        assertTrue(review.staleLockReset)
        assertFalse(review.targetLockInStableSet)
        assertNull(review.matchedTargetId)
    }

    @Test
    fun nextFrameCanConfirmARealStableTarget() {
        assertTrue(
            TrainingArenaTargetStateMath.pendingTargetConfirmed(
                pendingCenter = point(1143.0, 593.0),
                currentCenter = point(1145.0, 592.0),
                matchTolerancePx = 40.0,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.pendingTargetConfirmed(
                pendingCenter = point(1582.0, 459.0),
                currentCenter = point(1145.0, 592.0),
                matchTolerancePx = 40.0,
            ),
        )
    }

    @Test
    fun pendingTargetSurvivesOneStableGuideDropout() {
        val matchedTargetId = TrainingArenaTargetStateMath.pendingTargetMatchDuringGuideDropout(
            pendingCenter = point(1143.0, 593.0),
            stableTargets = listOf(
                target("pending_real", 1145.0, 592.0, 20.27),
                target("other_real", 1483.0, 690.0, 20.27),
            ),
            matchTolerancePx = 40.0,
            currentStableGuideTargetPresent = false,
            stableActionableFrame = true,
        )

        assertEquals("pending_real", matchedTargetId)
    }

    @Test
    fun pendingTargetDropoutRecoveryRequiresCleanFrameWithoutFreshGuide() {
        val stableTargets = listOf(target("pending_real", 1145.0, 592.0, 20.27))

        assertNull(
            TrainingArenaTargetStateMath.pendingTargetMatchDuringGuideDropout(
                pendingCenter = point(1143.0, 593.0),
                stableTargets = stableTargets,
                matchTolerancePx = 40.0,
                currentStableGuideTargetPresent = true,
                stableActionableFrame = true,
            ),
        )
        assertNull(
            TrainingArenaTargetStateMath.pendingTargetMatchDuringGuideDropout(
                pendingCenter = point(1143.0, 593.0),
                stableTargets = stableTargets,
                matchTolerancePx = 40.0,
                currentStableGuideTargetPresent = false,
                stableActionableFrame = false,
            ),
        )
        assertNull(
            TrainingArenaTargetStateMath.pendingTargetMatchDuringGuideDropout(
                pendingCenter = point(1582.0, 459.0),
                stableTargets = stableTargets,
                matchTolerancePx = 40.0,
                currentStableGuideTargetPresent = false,
                stableActionableFrame = true,
            ),
        )
    }

    @Test
    fun temporalGuideTrustRequiresStableFrameAndPriorCenterMatch() {
        val current = point(574.0, 275.0)
        val pending = point(569.0, 269.0)

        assertTrue(
            TrainingArenaTargetStateMath.isTemporallyTrustedGuideTarget(
                currentGuideCenter = current,
                lockedCenter = null,
                pendingCenter = pending,
                matchTolerancePx = 40.0,
                stableActionableFrame = true,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.isTemporallyTrustedGuideTarget(
                currentGuideCenter = current,
                lockedCenter = null,
                pendingCenter = pending,
                matchTolerancePx = 40.0,
                stableActionableFrame = false,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.isTemporallyTrustedGuideTarget(
                currentGuideCenter = current,
                lockedCenter = point(700.0, 400.0),
                pendingCenter = null,
                matchTolerancePx = 40.0,
                stableActionableFrame = true,
            ),
        )
    }

    @Test
    fun attachedCircularCoreCanEnterGuideTargetSearchWithoutBecomingTheCueBall() {
        assertTrue(
            TrainingArenaTargetStateMath.isGuideSearchCueCoreCandidate(
                source = "circular_core_from_attached_component",
                selectedAsStableCueBall = false,
                touchesTableEdge = false,
                radiusRatio = 21.826 / 18.708,
                effectiveAspectRatio = 2.0,
                effectiveFillRatio = 0.357,
                distanceToCueBallPx = 340.26,
                minimumTargetDistancePx = 84.19,
            ),
        )
    }

    @Test
    fun collisionMarkerAndCueBallCannotEnterGuideTargetSearch() {
        assertFalse(
            TrainingArenaTargetStateMath.isGuideSearchCueCoreCandidate(
                source = "raw_white_component",
                selectedAsStableCueBall = false,
                touchesTableEdge = false,
                radiusRatio = 17.149 / 18.708,
                effectiveAspectRatio = 1.22,
                effectiveFillRatio = 0.232,
                distanceToCueBallPx = 300.24,
                minimumTargetDistancePx = 84.19,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.isGuideSearchCueCoreCandidate(
                source = "circular_core_from_attached_component",
                selectedAsStableCueBall = true,
                touchesTableEdge = true,
                radiusRatio = 1.0,
                effectiveAspectRatio = 1.09,
                effectiveFillRatio = 0.364,
                distanceToCueBallPx = 0.0,
                minimumTargetDistancePx = 84.19,
            ),
        )
    }

    @Test
    fun staleLockWaitStreakNeverExceedsTwoFrames() {
        var streak = 0
        repeat(35) {
            streak = TrainingArenaTargetStateMath.nextStaleLockWaitStreak(
                previousStreak = streak,
                status = "locked_target_unstable",
            )
        }

        assertEquals(2, streak)
        assertTrue(TrainingArenaTargetStateMath.shouldResetStaleLock("locked_target_unstable", streak))
    }

    @Test
    fun normalSmallRealBallRemainsStable() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 3,
            hudTargetCount = 3,
            targets = listOf(
                target("real_small", 710.0, 812.0, 17.15),
                target("real_mid", 900.0, 700.0, 20.27),
                target("real_large", 1100.0, 600.0, 21.05),
            ),
        )

        assertTrue("real_small" in review.stableTargetIds)
    }

    @Test
    fun singleBallTrainingAcceptsObservedOnePointThreeThreeRadiusTarget() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 3,
            hudTargetCount = 1,
            targets = listOf(
                target("undersized_overlay", 1856.0, 621.0, 9.35, aspect = 1.20, fill = 0.533),
                target("red_object_ball", 1361.0, 746.0, 18.71, aspect = 1.091, fill = 0.636),
                target("uncountable_projection", 594.0, 680.0, 12.47, countable = false, fill = 0.375),
            ),
        )

        assertEquals(14.03, review.robustRadiusPx!!, 1e-3)
        assertTrue("red_object_ball" in review.stableTargetIds)
        assertFalse("undersized_overlay" in review.stableTargetIds)
        assertEquals(
            "radius_below_stable_band",
            review.rejectedTargets.single { it.id == "undersized_overlay" }.reason,
        )
    }

    @Test
    fun singleBallTrainingAcceptsObservedOnePointFourSevenRadiusTarget() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 3,
            hudTargetCount = 1,
            targets = listOf(
                target("undersized_overlay", 1760.0, 687.0, 7.79, aspect = 1.25, fill = 0.80),
                target("red_object_ball", 872.0, 499.0, 21.83, aspect = 1.167, fill = 0.589),
                target("uncountable_prediction", 390.0, 474.0, 15.59, countable = false, fill = 0.267),
            ),
        )

        assertEquals(14.81, review.robustRadiusPx!!, 1e-3)
        assertTrue("red_object_ball" in review.stableTargetIds)
        assertFalse("undersized_overlay" in review.stableTargetIds)
    }

    @Test
    fun twoBallTrainingAcceptsGuideAttachedOnePointFourSevenRadiusTarget() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 4,
            hudTargetCount = 2,
            targets = listOf(
                target("red_object_ball", 872.0, 499.0, 21.83, aspect = 1.167, fill = 0.589),
                target("yellow_object_ball", 1190.0, 730.0, 14.81, aspect = 1.10, fill = 0.63),
                target("undersized_overlay", 1760.0, 687.0, 7.79, aspect = 1.25, fill = 0.80),
                target("uncountable_prediction", 390.0, 474.0, 15.59, countable = false, fill = 0.267),
            ),
        )

        assertTrue("red_object_ball" in review.stableTargetIds)
        assertTrue("yellow_object_ball" in review.stableTargetIds)
        assertFalse("undersized_overlay" in review.stableTargetIds)
    }

    @Test
    fun currentGuideCanRecoverRealTargetFromPredictionLineRadiusDistortion() {
        val targets = listOf(
            target("real_1", 500.0, 400.0, 23.38),
            target("real_2", 600.0, 400.0, 23.38),
            target("real_3", 700.0, 400.0, 23.38),
            target("real_4", 800.0, 400.0, 23.38),
            target("real_5", 900.0, 400.0, 23.38),
            target("real_6", 1000.0, 400.0, 23.38),
            target("guide_real", 1498.0, 765.0, 32.74, aspect = 2.10),
            target("other_large_fragment", 1400.0, 700.0, 35.84, aspect = 1.28),
        )

        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 8,
            hudTargetCount = 8,
            targets = targets,
            guideAssociatedTargetIds = setOf("guide_real"),
        )

        assertTrue("guide_real" in review.stableTargetIds)
        assertTrue("guide_real" in review.guideRecoveredTargetIds)
        assertFalse("other_large_fragment" in review.stableTargetIds)
    }

    @Test
    fun currentGuideCanRecoverSmallFragmentButNotExtremeArtifact() {
        val recoverable = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 8,
            hudTargetCount = 8,
            targets = listOf(
                target("real_1", 500.0, 400.0, 21.05),
                target("real_2", 600.0, 400.0, 21.05),
                target("real_3", 700.0, 400.0, 21.05),
                target("real_4", 800.0, 400.0, 21.05),
                target("real_5", 900.0, 400.0, 21.05),
                target("real_6", 1000.0, 400.0, 21.05),
                target("real_7", 1100.0, 400.0, 21.05),
                target("guide_real", 1498.0, 746.0, 14.03, aspect = 1.29),
            ),
            guideAssociatedTargetIds = setOf("guide_real"),
        )
        val extreme = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 8,
            hudTargetCount = 8,
            targets = listOf(
                target("real_1", 500.0, 400.0, 21.05),
                target("real_2", 600.0, 400.0, 21.05),
                target("real_3", 700.0, 400.0, 21.05),
                target("real_4", 800.0, 400.0, 21.05),
                target("real_5", 900.0, 400.0, 21.05),
                target("real_6", 1000.0, 400.0, 21.05),
                target("real_7", 1100.0, 400.0, 21.05),
                target("guide_artifact", 1498.0, 746.0, 8.0, aspect = 3.0),
            ),
            guideAssociatedTargetIds = setOf("guide_artifact"),
        )

        assertTrue("guide_real" in recoverable.stableTargetIds)
        assertFalse("guide_artifact" in extreme.stableTargetIds)
    }

    @Test
    fun currentGuideRecoversRuntimeHalfRadiusUncountableTargetOnlyOnGuide() {
        val targets = listOf(
            target("real_1", 500.0, 400.0, 24.94),
            target("real_2", 600.0, 400.0, 24.94),
            target("real_3", 700.0, 400.0, 24.94),
            target("real_4", 800.0, 400.0, 24.94),
            target("guide_real", 1498.0, 746.0, 12.47, aspect = 1.0, countable = false),
            target("nonguide_fragment", 1300.0, 700.0, 12.47, aspect = 1.0, countable = false),
        )

        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 8,
            hudTargetCount = 8,
            targets = targets,
            guideAssociatedTargetIds = setOf("guide_real"),
        )

        assertTrue("guide_real" in review.stableTargetIds)
        assertTrue("guide_real" in review.guideRecoveredTargetIds)
        assertFalse("nonguide_fragment" in review.stableTargetIds)
    }

    @Test
    fun currentGuideRecoversRuntimeOnePointFiveTwoFourRatioDespiteLateGameHudMismatch() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 4,
            hudTargetCount = 8,
            targets = listOf(
                target("real_1", 500.0, 400.0, 16.37),
                target("real_2", 600.0, 400.0, 16.37),
                target("real_3", 700.0, 400.0, 16.37),
                target("guide_real", 1498.0, 746.0, 24.94),
            ),
            guideAssociatedTargetIds = setOf("guide_real"),
        )

        assertFalse(review.rawTargetSetExecutable)
        assertTrue("guide_real" in review.stableTargetIds)
        assertTrue("guide_real" in review.guideRecoveredTargetIds)
    }

    @Test
    fun compactOnePointSixOneFiveGuideClusterRequiresTemporalTrust() {
        val targets = listOf(
            target("real_1", 500.0, 400.0, 20.27),
            target("real_2", 600.0, 400.0, 20.27),
            target("real_3", 700.0, 400.0, 20.27),
            target(
                id = "guide_touching_cluster",
                x = 574.0,
                y = 275.0,
                radius = 20.27 * 1.615,
                aspect = 1.105,
                fill = 0.452,
            ),
        )
        val withoutTemporalTrust = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 5,
            hudTargetCount = 8,
            targets = targets,
            guideAssociatedTargetIds = setOf("guide_touching_cluster"),
        )
        val withTemporalTrust = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 5,
            hudTargetCount = 8,
            targets = targets,
            guideAssociatedTargetIds = setOf("guide_touching_cluster"),
            temporallyTrustedGuideClusterTargetIds = setOf("guide_touching_cluster"),
        )

        assertFalse("guide_touching_cluster" in withoutTemporalTrust.stableTargetIds)
        assertTrue("guide_touching_cluster" in withTemporalTrust.stableTargetIds)
        assertTrue("guide_touching_cluster" in withTemporalTrust.guideRecoveredTargetIds)
        assertTrue(
            "guide_touching_cluster" in withTemporalTrust.temporallyTrustedGuideClusterRecoveredTargetIds,
        )
        val rejection = withoutTemporalTrust.rejectedTargets.single { it.id == "guide_touching_cluster" }
        assertEquals("radius_above_stable_band", rejection.reason)
        assertEquals(574.0, rejection.center.x, 0.001)
        assertEquals(275.0, rejection.center.y, 0.001)
        assertEquals(0.452, rejection.fillRatio, 0.001)
        assertEquals("legacy_ball_component", rejection.source)
        assertTrue(rejection.guideAssociated)
        assertFalse(rejection.temporallyTrustedGuideCluster)
    }

    @Test
    fun temporalGuideClusterRecoveryStillRejectsUnsafeComponents() {
        fun review(
            id: String,
            radiusRatio: Double,
            aspect: Double,
            fill: Double,
            countable: Boolean = true,
        ) = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 4,
            hudTargetCount = 8,
            targets = listOf(
                target("real_1", 500.0, 400.0, 20.0),
                target("real_2", 600.0, 400.0, 20.0),
                target("real_3", 700.0, 400.0, 20.0),
                target(id, 574.0, 275.0, 20.0 * radiusRatio, aspect, countable, fill),
            ),
            guideAssociatedTargetIds = setOf(id),
            temporallyTrustedGuideClusterTargetIds = setOf(id),
        )

        assertFalse("sparse" in review("sparse", 1.615, 1.105, 0.35).stableTargetIds)
        assertFalse("elongated" in review("elongated", 1.615, 1.55, 0.452).stableTargetIds)
        assertFalse("oversized" in review("oversized", 2.05, 1.105, 0.452).stableTargetIds)
        assertFalse("uncountable" in review("uncountable", 1.615, 1.105, 0.452, false).stableTargetIds)
    }

    @Test
    fun currentGuideStillRejectsTargetsOutsideRuntimeRecoveryBand() {
        val review = TrainingArenaTargetStateMath.reviewStableTargets(
            rawVisualTargetCount = 8,
            hudTargetCount = 8,
            targets = listOf(
                target("real_1", 500.0, 400.0, 20.0),
                target("real_2", 600.0, 400.0, 20.0),
                target("guide_too_small", 1400.0, 700.0, 9.0),
                target("guide_too_large", 1500.0, 700.0, 32.0),
            ),
            guideAssociatedTargetIds = setOf("guide_too_small", "guide_too_large"),
        )

        assertFalse("guide_too_small" in review.stableTargetIds)
        assertFalse("guide_too_large" in review.stableTargetIds)
    }

    @Test
    fun rankedModeDoesNotUseTrainingTargetStateRules() {
        assertFalse(TrainingArenaTargetStateMath.appliesTo("8_ball_ranked"))
        assertTrue(TrainingArenaTargetStateMath.appliesTo("8_ball_training_arena"))
    }

    @Test
    fun geometryTargetBootstrapRequiresTrustedStableTargetsAndNoExistingTargetState() {
        assertTrue(
            TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
                currentTargetPresent = false,
                lockedTargetPresent = false,
                pendingTargetPresent = false,
                rawTargetSetExecutable = true,
                stableTargetCount = 6,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
                currentTargetPresent = false,
                lockedTargetPresent = false,
                pendingTargetPresent = false,
                rawTargetSetExecutable = false,
                stableTargetCount = 6,
            ),
        )
        assertTrue(
            TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
                currentTargetPresent = false,
                lockedTargetPresent = false,
                pendingTargetPresent = false,
                rawTargetSetExecutable = false,
                stableTargetCountCloseToHud = true,
                stableTargetCount = 6,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
                currentTargetPresent = false,
                lockedTargetPresent = true,
                pendingTargetPresent = false,
                rawTargetSetExecutable = true,
                stableTargetCount = 6,
            ),
        )
        assertFalse(
            TrainingArenaTargetStateMath.shouldBootstrapGeometryTarget(
                currentTargetPresent = false,
                lockedTargetPresent = false,
                pendingTargetPresent = true,
                rawTargetSetExecutable = true,
                stableTargetCount = 6,
            ),
        )
    }

    @Test
    fun consecutiveScreenshotFailuresStopAtFourthFailure() {
        assertFalse(TrainingArenaTargetStateMath.shouldStopAfterScreenshotFailure(3))
        assertTrue(TrainingArenaTargetStateMath.shouldStopAfterScreenshotFailure(4))
    }

    @Test
    fun fallbackAndStaleSamplesAreExplicitlyNotTrainable() {
        val fallback = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = true,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(
                keepCurrentDirectionFullPower = true,
                physicalInvalidFallback = true,
            ),
        )
        val stale = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = true,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(staleLockReset = true),
        )

        assertEquals(false, fallback.aimControlTrainable)
        assertEquals(false, fallback.candidateSelectionTrainable)
        assertEquals(false, stale.aimControlTrainable)
        assertEquals(false, stale.candidateSelectionTrainable)
    }

    @Test
    fun cuePerceptionAndWatchdogResetSamplesAreNotTrainable() {
        val perceptionFailure = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = true,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(cuePerceptionFailure = true),
        )
        val watchdogReset = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = true,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(
                perceptionReset = true,
                stableActionableTimeout = true,
            ),
        )

        assertEquals(false, perceptionFailure.aimControlTrainable)
        assertEquals(false, perceptionFailure.candidateSelectionTrainable)
        assertEquals(false, watchdogReset.aimControlTrainable)
        assertEquals(false, watchdogReset.candidateSelectionTrainable)
    }

    @Test
    fun normalTrainingAndRankedSamplesKeepExistingReviewSemantics() {
        val normalTraining = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = true,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(),
        )
        val ranked = TrainingArenaTargetStateMath.controlTrainability(
            trainingArenaMode = false,
            signals = TrainingArenaTargetStateMath.TrainingBoundarySignals(keepCurrentDirectionFullPower = true),
        )

        assertNull(normalTraining.aimControlTrainable)
        assertNull(normalTraining.candidateSelectionTrainable)
        assertNull(ranked.aimControlTrainable)
        assertNull(ranked.candidateSelectionTrainable)
    }

    private fun target(
        id: String,
        x: Double,
        y: Double,
        radius: Double,
        aspect: Double = 1.0,
        countable: Boolean = true,
        fill: Double = 0.62,
        source: String = "legacy_ball_component",
    ): TrainingArenaTargetStateMath.TargetObservation {
        val height = radius * 2.0
        return TrainingArenaTargetStateMath.TargetObservation(
            id = id,
            center = point(x, y),
            radiusPx = radius,
            boxWidthPx = height * aspect,
            boxHeightPx = height,
            fillRatio = fill,
            countable = countable,
            source = source,
        )
    }

    private fun point(x: Double, y: Double) = TrainingArenaTargetStateMath.Point(x, y)
}
