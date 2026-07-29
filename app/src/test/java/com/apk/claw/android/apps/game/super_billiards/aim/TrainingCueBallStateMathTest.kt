package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingCueBallStateMathTest {
    @Test
    fun attachedLineComponentCanUseCircularCoreWithoutLegacyThresholdRelaxation() {
        val candidate = candidate(
            id = "real_cue_with_line",
            rawArea = 137,
            rawWidth = 43.0,
            rawHeight = 11.0,
            rawFill = 0.29,
            rawCircularity = 0.08,
            effectiveArea = 91,
            effectiveWidth = 12.0,
            effectiveHeight = 11.0,
            effectiveFill = 0.69,
            effectiveCircularity = 0.46,
            touchesGuide = true,
            touchesStick = true,
            legacyRejectReasons = listOf(
                "legacy_component_max_side_above_38",
                "legacy_component_aspect_above_2.35",
                "legacy_cue_fill_below_0.34",
            ),
        )

        val review = TrainingCueBallStateMath.reviewCandidates(listOf(candidate), expectedRadiusPx = 6.0).single()

        assertTrue(review.valid)
        assertTrue(review.rejectReasons.isEmpty())
        assertEquals(3, review.observation.legacyRejectReasons.size)
    }

    @Test
    fun roundWhiteArtifactWithoutGuideOrTrackAnchorIsRejected() {
        val review = TrainingCueBallStateMath.reviewCandidates(
            candidates = listOf(candidate(id = "white_number_spot", touchesGuide = false, touchesStick = false, anchored = false)),
            expectedRadiusPx = 6.0,
        ).single()

        assertFalse(review.valid)
        assertTrue("no_cue_guide_or_track_anchor" in review.rejectReasons)
    }

    @Test
    fun whiteTargetMarkerIsRejectedEvenWhenItLooksGuideAnchored() {
        val targetMarker = candidate(
            id = "target_marker",
            rawArea = 20,
            rawWidth = 6.0,
            rawHeight = 5.0,
            rawFill = 0.67,
            rawCircularity = 0.37,
            effectiveArea = 20,
            effectiveWidth = 6.0,
            effectiveHeight = 5.0,
            effectiveFill = 0.67,
            effectiveCircularity = 0.37,
            overlapsDetectedTargetBall = true,
        )
        val realCue = candidate(
            id = "real_cue_attached_to_guide",
            rawArea = 132,
            rawWidth = 39.0,
            rawHeight = 11.0,
            rawFill = 0.31,
            rawCircularity = 0.15,
            effectiveArea = 95,
            effectiveWidth = 11.0,
            effectiveHeight = 11.0,
            effectiveFill = 0.79,
            effectiveCircularity = 0.62,
        )

        val tracker = TrainingCueBallStateMath.Tracker()
        val frame = tracker.observe(1, listOf(targetMarker, realCue), 6.0, frameEligibleForConfirmation = true)
        val markerReview = frame.candidateReviews.single { it.observation.id == "target_marker" }

        assertFalse(markerReview.valid)
        assertTrue("inside_detected_target_ball" in markerReview.rejectReasons)
        assertEquals("real_cue_attached_to_guide", frame.selectedCueCandidateId)
    }

    @Test
    fun ballScaleCueCorePreventsGuideFragmentFromShrinkingExpectedRadius() {
        val expectedRadius = TrainingCueBallStateMath.resolveExpectedRadiusPx(
            stableRadiusPx = 4.0,
            targetRadiusPx = 4.0,
            cueCoreRadiusCandidates = listOf(7.5),
            fallbackRadiusPx = 6.0,
            minRadiusPx = 4.0,
            maxRadiusPx = 13.0,
        )
        val guideFragment = candidate(
            id = "guide_fragment",
            rawArea = 14,
            rawWidth = 5.0,
            rawHeight = 8.0,
            rawFill = 0.35,
            rawCircularity = 0.22,
            effectiveArea = 14,
            effectiveWidth = 5.0,
            effectiveHeight = 8.0,
            effectiveFill = 0.35,
            effectiveCircularity = 0.22,
            estimatedRadius = 4.0,
        )
        val realCueCore = candidate(
            id = "real_cue_core",
            rawArea = 121,
            rawWidth = 27.0,
            rawHeight = 15.0,
            rawFill = 0.30,
            rawCircularity = 0.16,
            effectiveArea = 91,
            effectiveWidth = 11.0,
            effectiveHeight = 11.0,
            effectiveFill = 0.75,
            effectiveCircularity = 0.46,
            estimatedRadius = 5.5,
            source = "circular_core_from_attached_component",
        )

        val frame = TrainingCueBallStateMath.Tracker().observe(
            step = 1,
            candidates = listOf(guideFragment, realCueCore),
            expectedRadiusPx = expectedRadius,
            frameEligibleForConfirmation = true,
        )

        assertEquals(7.5, expectedRadius, 1e-6)
        assertFalse(frame.candidateReviews.single { it.observation.id == "guide_fragment" }.valid)
        assertEquals("real_cue_core", frame.selectedCueCandidateId)
    }

    @Test
    fun patternedCueRayCanAnchorNearContactCueBallWithoutTargetGuideMatch() {
        assertTrue(TrainingCueBallStateMath.isCueRayAnchor(hits = 14, checkedSamples = 28, longestRun = 6))
    }

    @Test
    fun scatteredBrightPixelsCannotPretendToBeCueRayAnchor() {
        assertFalse(TrainingCueBallStateMath.isCueRayAnchor(hits = 14, checkedSamples = 28, longestRun = 2))
    }

    @Test
    fun realCueBallNearCushionIsNotRejectedOnlyForEdgeProximity() {
        val nearEdge = candidate().copy(touchesTableEdge = true)

        val review = TrainingCueBallStateMath.reviewCandidates(listOf(nearEdge), expectedRadiusPx = 6.0).single()

        assertTrue(review.valid)
    }

    @Test
    fun newCueBallRequiresTwoCleanFramesBeforeExecution() {
        val tracker = TrainingCueBallStateMath.Tracker()

        val first = tracker.observe(1, listOf(candidate()), 6.0, frameEligibleForConfirmation = true)
        val second = tracker.observe(2, listOf(candidate(centerX = 101.0, centerY = 100.5)), 6.0, frameEligibleForConfirmation = true)

        assertFalse(first.currentFrameConfirmed)
        assertEquals("cue_ball_pending_confirmation", first.detectionStatus)
        assertTrue(second.currentFrameConfirmed)
        assertEquals("stable_cue_ball_confirmed_across_frames", second.detectionStatus)
        assertEquals(2, second.state.stableCueBallTrackAge)
    }

    @Test
    fun stronglyAnchoredCircularCueCoreCanExecuteOnTheFirstCleanFrame() {
        val tracker = TrainingCueBallStateMath.Tracker()

        val first = tracker.observe(
            step = 1,
            candidates = listOf(candidate(source = "circular_core_from_attached_component")),
            expectedRadiusPx = 6.0,
            frameEligibleForConfirmation = true,
        )

        assertTrue(first.currentFrameConfirmed)
        assertEquals("stable_cue_ball_confirmed_strong_anchor", first.detectionStatus)
        assertEquals(1, first.state.stableCueBallTrackAge)
    }

    @Test
    fun oneMissingFrameCannotBlindlyExecuteAndThenRecovers() {
        val tracker = stableTracker()

        val missing = tracker.observe(3, emptyList(), 6.0, frameEligibleForConfirmation = true)
        val recovered = tracker.observe(4, listOf(candidate(centerX = 101.0)), 6.0, frameEligibleForConfirmation = true)

        assertFalse(missing.currentFrameConfirmed)
        assertEquals("stable_cue_ball_reacquire_wait", missing.detectionStatus)
        assertEquals(1, missing.state.stableCueBallMissingFrameCount)
        assertTrue(recovered.currentFrameConfirmed)
        assertEquals(0, recovered.state.stableCueBallMissingFrameCount)
    }

    @Test
    fun thirdConsecutiveMissingFrameClearsTrack() {
        val tracker = stableTracker()

        tracker.observe(3, emptyList(), 6.0, true)
        tracker.observe(4, emptyList(), 6.0, true)
        val lost = tracker.observe(5, emptyList(), 6.0, true)

        assertEquals("stable_cue_ball_track_lost", lost.detectionStatus)
        assertTrue(lost.perceptionStateResetRequired)
        assertNull(lost.state.stableCueBallCenter)
        assertEquals("stable_cue_ball_track_lost", lost.state.lastResetReason)
    }

    @Test
    fun transientMovingFrameDoesNotAgeMissingCounter() {
        val tracker = stableTracker()

        val moving = tracker.observe(3, emptyList(), 6.0, frameEligibleForConfirmation = false)

        assertEquals("cue_ball_tracking_paused_transient", moving.detectionStatus)
        assertEquals(0, moving.state.stableCueBallMissingFrameCount)
        assertFalse(moving.currentFrameConfirmed)
    }

    private fun stableTracker(): TrainingCueBallStateMath.Tracker {
        val tracker = TrainingCueBallStateMath.Tracker()
        tracker.observe(1, listOf(candidate()), 6.0, true)
        tracker.observe(2, listOf(candidate(centerX = 100.5)), 6.0, true)
        return tracker
    }

    private fun candidate(
        id: String = "cue",
        centerX: Double = 100.0,
        centerY: Double = 100.0,
        rawArea: Int = 92,
        rawWidth: Double = 12.0,
        rawHeight: Double = 11.0,
        rawFill: Double = 0.69,
        rawCircularity: Double = 0.46,
        effectiveArea: Int = 92,
        effectiveWidth: Double = 12.0,
        effectiveHeight: Double = 11.0,
        effectiveFill: Double = 0.69,
        effectiveCircularity: Double = 0.46,
        estimatedRadius: Double = 6.0,
        touchesGuide: Boolean = true,
        touchesStick: Boolean = true,
        anchored: Boolean = true,
        overlapsDetectedTargetBall: Boolean = false,
        legacyRejectReasons: List<String> = emptyList(),
        source: String = "test",
    ) = TrainingCueBallStateMath.CandidateObservation(
        id = id,
        center = TrainingCueBallStateMath.Point(centerX, centerY),
        areaPx = rawArea,
        boxWidthPx = rawWidth,
        boxHeightPx = rawHeight,
        estimatedRadiusPx = estimatedRadius,
        aspectRatio = maxOf(rawWidth, rawHeight) / minOf(rawWidth, rawHeight),
        fillRatio = rawFill,
        circularity = rawCircularity,
        effectiveAreaPx = effectiveArea,
        effectiveBoxWidthPx = effectiveWidth,
        effectiveBoxHeightPx = effectiveHeight,
        effectiveAspectRatio = maxOf(effectiveWidth, effectiveHeight) / minOf(effectiveWidth, effectiveHeight),
        effectiveFillRatio = effectiveFill,
        effectiveCircularity = effectiveCircularity,
        insideTable = true,
        overlapsDetectedTargetBall = overlapsDetectedTargetBall,
        distanceToLastStableCueBallPx = 0.0.takeIf { anchored },
        distanceToGuideOriginPx = 0.0.takeIf { anchored },
        distanceToCueStickAxisPx = 0.0.takeIf { anchored },
        distanceToPredictionLineOriginPx = 0.0.takeIf { anchored },
        touchesGuideLine = touchesGuide,
        touchesCueStick = touchesStick,
        touchesTableEdge = false,
        source = source,
        legacyRejectReasons = legacyRejectReasons,
    )
}
