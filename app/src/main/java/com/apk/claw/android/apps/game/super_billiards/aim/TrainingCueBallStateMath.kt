package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TrainingCueBallStateMath {
    const val MAX_MISSING_FRAME_COUNT = 3

    private const val MIN_RADIUS_RATIO = 0.58
    private const val MAX_RADIUS_RATIO = 1.72
    private const val MAX_EFFECTIVE_ASPECT_RATIO = 2.15
    private const val MIN_EFFECTIVE_FILL_RATIO = 0.20
    private const val MIN_EFFECTIVE_CIRCULARITY = 0.11
    private const val MIN_CUE_RAY_CHECKED_SAMPLES = 8
    private const val MIN_CUE_RAY_HITS = 6
    private const val MIN_CUE_RAY_HIT_RATIO = 0.34
    private const val MIN_CUE_RAY_LONGEST_RUN = 5
    private const val MIN_STRONG_ANCHORED_CUE_SCORE = 0.58

    data class Point(val x: Double, val y: Double)

    data class CandidateObservation(
        val id: String,
        val center: Point,
        val areaPx: Int,
        val boxWidthPx: Double,
        val boxHeightPx: Double,
        val estimatedRadiusPx: Double,
        val aspectRatio: Double,
        val fillRatio: Double,
        val circularity: Double,
        val effectiveAreaPx: Int,
        val effectiveBoxWidthPx: Double,
        val effectiveBoxHeightPx: Double,
        val effectiveAspectRatio: Double,
        val effectiveFillRatio: Double,
        val effectiveCircularity: Double,
        val insideTable: Boolean,
        val overlapsDetectedTargetBall: Boolean = false,
        val distanceToLastStableCueBallPx: Double?,
        val distanceToGuideOriginPx: Double?,
        val distanceToCueStickAxisPx: Double?,
        val distanceToPredictionLineOriginPx: Double?,
        val touchesGuideLine: Boolean,
        val touchesCueStick: Boolean,
        val touchesTableEdge: Boolean,
        val source: String,
        val legacyRejectReasons: List<String> = emptyList(),
    )

    data class CandidateReview(
        val observation: CandidateObservation,
        val cueCandidateScore: Double,
        val rejectReasons: List<String>,
    ) {
        val valid: Boolean get() = rejectReasons.isEmpty()
    }

    data class StableCueBallState(
        val stableCueBallCenter: Point? = null,
        val stableCueBallRadius: Double? = null,
        val stableCueBallConfidence: Double = 0.0,
        val stableCueBallTrackAge: Int = 0,
        val stableCueBallLastSeenStep: Int? = null,
        val stableCueBallMissingFrameCount: Int = 0,
        val stableCueBallSource: String? = null,
        val stableCueBallPendingCenter: Point? = null,
        val stableCueBallPendingRadius: Double? = null,
        val stableCueBallPendingCandidateId: String? = null,
        val lastResetReason: String? = null,
    )

    data class FrameReview(
        val step: Int,
        val candidateReviews: List<CandidateReview>,
        val selectedCueCandidateId: String?,
        val selectedStableCueBallCandidateId: String?,
        val currentFrameConfirmed: Boolean,
        val detectionStatus: String,
        val detectionConfidence: Double,
        val perceptionStateResetRequired: Boolean,
        val state: StableCueBallState,
    )

    class Tracker(
        initialState: StableCueBallState = StableCueBallState(),
    ) {
        var state: StableCueBallState = initialState
            private set

        private var lastObservedStep: Int? = null
        private var lastFrameReview: FrameReview? = null

        fun observe(
            step: Int,
            candidates: List<CandidateObservation>,
            expectedRadiusPx: Double,
            frameEligibleForConfirmation: Boolean,
        ): FrameReview {
            if (lastObservedStep == step) return lastFrameReview ?: frameReviewWithoutMutation(step, candidates, expectedRadiusPx)

            val reviews = reviewCandidates(candidates, expectedRadiusPx)
            val bestValid = reviews.filter { it.valid }.maxByOrNull { it.cueCandidateScore }
            val previousState = state
            val stableCenter = previousState.stableCueBallCenter
            val stableRadius = previousState.stableCueBallRadius
            val stableMatch = if (stableCenter != null && stableRadius != null) {
                reviews.filter { it.valid }
                    .filter { matches(stableCenter, stableRadius, it.observation.center, it.observation.estimatedRadiusPx) }
                    .maxByOrNull { it.cueCandidateScore }
            } else {
                null
            }

            val review = when {
                !frameEligibleForConfirmation -> {
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = bestValid?.observation?.id,
                        selectedStableCueBallCandidateId = null,
                        currentFrameConfirmed = false,
                        detectionStatus = "cue_ball_tracking_paused_transient",
                        detectionConfidence = bestValid?.cueCandidateScore ?: previousState.stableCueBallConfidence,
                        perceptionStateResetRequired = false,
                        state = previousState,
                    )
                }
                stableCenter != null && stableRadius != null && stableMatch != null -> {
                    val candidate = stableMatch.observation
                    state = previousState.copy(
                        stableCueBallCenter = blend(stableCenter, candidate.center, 0.35),
                        stableCueBallRadius = stableRadius * 0.65 + candidate.estimatedRadiusPx * 0.35,
                        stableCueBallConfidence = stableMatch.cueCandidateScore,
                        stableCueBallTrackAge = previousState.stableCueBallTrackAge + 1,
                        stableCueBallLastSeenStep = step,
                        stableCueBallMissingFrameCount = 0,
                        stableCueBallSource = candidate.source,
                        stableCueBallPendingCenter = null,
                        stableCueBallPendingRadius = null,
                        stableCueBallPendingCandidateId = null,
                        lastResetReason = null,
                    )
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = candidate.id,
                        selectedStableCueBallCandidateId = candidate.id,
                        currentFrameConfirmed = true,
                        detectionStatus = "stable_cue_ball_confirmed_current_frame",
                        detectionConfidence = stableMatch.cueCandidateScore,
                        perceptionStateResetRequired = false,
                        state = state,
                    )
                }
                stableCenter != null && stableRadius != null -> {
                    val missingCount = previousState.stableCueBallMissingFrameCount + 1
                    if (missingCount >= MAX_MISSING_FRAME_COUNT) {
                        state = StableCueBallState(lastResetReason = "stable_cue_ball_track_lost")
                        FrameReview(
                            step = step,
                            candidateReviews = reviews,
                            selectedCueCandidateId = bestValid?.observation?.id,
                            selectedStableCueBallCandidateId = null,
                            currentFrameConfirmed = false,
                            detectionStatus = "stable_cue_ball_track_lost",
                            detectionConfidence = bestValid?.cueCandidateScore ?: 0.0,
                            perceptionStateResetRequired = true,
                            state = state,
                        )
                    } else {
                        state = previousState.copy(stableCueBallMissingFrameCount = missingCount)
                        FrameReview(
                            step = step,
                            candidateReviews = reviews,
                            selectedCueCandidateId = bestValid?.observation?.id,
                            selectedStableCueBallCandidateId = null,
                            currentFrameConfirmed = false,
                            detectionStatus = "stable_cue_ball_reacquire_wait",
                            detectionConfidence = bestValid?.cueCandidateScore ?: previousState.stableCueBallConfidence,
                            perceptionStateResetRequired = false,
                            state = state,
                        )
                    }
                }
                bestValid == null -> {
                    state = previousState.copy(
                        stableCueBallPendingCenter = null,
                        stableCueBallPendingRadius = null,
                        stableCueBallPendingCandidateId = null,
                    )
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = null,
                        selectedStableCueBallCandidateId = null,
                        currentFrameConfirmed = false,
                        detectionStatus = "cue_ball_not_found",
                        detectionConfidence = 0.0,
                        perceptionStateResetRequired = false,
                        state = state,
                    )
                }
                isStrongAnchoredCue(bestValid) -> {
                    val candidate = bestValid.observation
                    state = StableCueBallState(
                        stableCueBallCenter = candidate.center,
                        stableCueBallRadius = candidate.estimatedRadiusPx,
                        stableCueBallConfidence = bestValid.cueCandidateScore,
                        stableCueBallTrackAge = 1,
                        stableCueBallLastSeenStep = step,
                        stableCueBallMissingFrameCount = 0,
                        stableCueBallSource = candidate.source,
                    )
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = candidate.id,
                        selectedStableCueBallCandidateId = candidate.id,
                        currentFrameConfirmed = true,
                        detectionStatus = "stable_cue_ball_confirmed_strong_anchor",
                        detectionConfidence = bestValid.cueCandidateScore,
                        perceptionStateResetRequired = false,
                        state = state,
                    )
                }
                previousState.stableCueBallPendingCenter != null &&
                    previousState.stableCueBallPendingRadius != null &&
                    matches(
                        previousState.stableCueBallPendingCenter,
                        previousState.stableCueBallPendingRadius,
                        bestValid.observation.center,
                        bestValid.observation.estimatedRadiusPx,
                    ) -> {
                    val candidate = bestValid.observation
                    state = StableCueBallState(
                        stableCueBallCenter = candidate.center,
                        stableCueBallRadius = candidate.estimatedRadiusPx,
                        stableCueBallConfidence = bestValid.cueCandidateScore,
                        stableCueBallTrackAge = 2,
                        stableCueBallLastSeenStep = step,
                        stableCueBallMissingFrameCount = 0,
                        stableCueBallSource = candidate.source,
                    )
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = candidate.id,
                        selectedStableCueBallCandidateId = candidate.id,
                        currentFrameConfirmed = true,
                        detectionStatus = "stable_cue_ball_confirmed_across_frames",
                        detectionConfidence = bestValid.cueCandidateScore,
                        perceptionStateResetRequired = false,
                        state = state,
                    )
                }
                else -> {
                    val candidate = bestValid.observation
                    state = previousState.copy(
                        stableCueBallPendingCenter = candidate.center,
                        stableCueBallPendingRadius = candidate.estimatedRadiusPx,
                        stableCueBallPendingCandidateId = candidate.id,
                        lastResetReason = null,
                    )
                    FrameReview(
                        step = step,
                        candidateReviews = reviews,
                        selectedCueCandidateId = candidate.id,
                        selectedStableCueBallCandidateId = null,
                        currentFrameConfirmed = false,
                        detectionStatus = "cue_ball_pending_confirmation",
                        detectionConfidence = bestValid.cueCandidateScore,
                        perceptionStateResetRequired = false,
                        state = state,
                    )
                }
            }

            lastObservedStep = step
            lastFrameReview = review
            return review
        }

        fun reset(reason: String) {
            state = StableCueBallState(lastResetReason = reason)
            lastObservedStep = null
            lastFrameReview = null
        }

        private fun frameReviewWithoutMutation(
            step: Int,
            candidates: List<CandidateObservation>,
            expectedRadiusPx: Double,
        ): FrameReview {
            val reviews = reviewCandidates(candidates, expectedRadiusPx)
            val best = reviews.filter { it.valid }.maxByOrNull { it.cueCandidateScore }
            return FrameReview(
                step = step,
                candidateReviews = reviews,
                selectedCueCandidateId = best?.observation?.id,
                selectedStableCueBallCandidateId = null,
                currentFrameConfirmed = false,
                detectionStatus = "duplicate_step_observation_ignored",
                detectionConfidence = best?.cueCandidateScore ?: 0.0,
                perceptionStateResetRequired = false,
                state = state,
            )
        }
    }

    fun reviewCandidates(
        candidates: List<CandidateObservation>,
        expectedRadiusPx: Double,
    ): List<CandidateReview> {
        val radius = expectedRadiusPx.coerceAtLeast(1.0)
        val minimumArea = max(16.0, PI * radius * radius * 0.20)
        val minimumSide = max(4.0, radius * 0.72)
        val maximumSide = max(18.0, radius * 3.0)
        val contextualDistance = max(30.0, radius * 4.5)
        return candidates.map { candidate ->
            val effectiveMinSide = min(candidate.effectiveBoxWidthPx, candidate.effectiveBoxHeightPx)
            val effectiveMaxSide = max(candidate.effectiveBoxWidthPx, candidate.effectiveBoxHeightPx)
            val radiusRatio = candidate.estimatedRadiusPx / radius
            val hasGuideAnchor = candidate.touchesCueStick ||
                candidate.touchesGuideLine ||
                candidate.distanceToGuideOriginPx?.let { it <= contextualDistance } == true ||
                candidate.distanceToPredictionLineOriginPx?.let { it <= contextualDistance } == true ||
                candidate.distanceToLastStableCueBallPx?.let { it <= contextualDistance } == true
            val rejectReasons = buildList {
                if (!candidate.insideTable) add("outside_table")
                if (candidate.overlapsDetectedTargetBall) add("inside_detected_target_ball")
                if (candidate.effectiveAreaPx < minimumArea) add("effective_area_too_small")
                if (effectiveMinSide < minimumSide) add("effective_min_side_too_small")
                if (effectiveMaxSide > maximumSide) add("effective_max_side_too_large")
                if (radiusRatio !in MIN_RADIUS_RATIO..MAX_RADIUS_RATIO) add("radius_outside_expected_band")
                if (!candidate.effectiveAspectRatio.isFinite() || candidate.effectiveAspectRatio > MAX_EFFECTIVE_ASPECT_RATIO) {
                    add("effective_aspect_too_large")
                }
                if (!candidate.effectiveFillRatio.isFinite() || candidate.effectiveFillRatio < MIN_EFFECTIVE_FILL_RATIO) {
                    add("effective_fill_too_low")
                }
                if (!candidate.effectiveCircularity.isFinite() || candidate.effectiveCircularity < MIN_EFFECTIVE_CIRCULARITY) {
                    add("effective_circularity_too_low")
                }
                if (!hasGuideAnchor) add("no_cue_guide_or_track_anchor")
            }
            CandidateReview(
                observation = candidate,
                cueCandidateScore = cueCandidateScore(candidate, radius),
                rejectReasons = rejectReasons,
            )
        }.sortedByDescending { it.cueCandidateScore }
    }

    fun isCueRayAnchor(
        hits: Int,
        checkedSamples: Int,
        longestRun: Int,
    ): Boolean = checkedSamples >= MIN_CUE_RAY_CHECKED_SAMPLES &&
        hits >= MIN_CUE_RAY_HITS &&
        hits.toDouble() / checkedSamples >= MIN_CUE_RAY_HIT_RATIO &&
        longestRun >= MIN_CUE_RAY_LONGEST_RUN

    fun resolveExpectedRadiusPx(
        stableRadiusPx: Double?,
        targetRadiusPx: Double?,
        cueCoreRadiusCandidates: List<Double>,
        fallbackRadiusPx: Double,
        minRadiusPx: Double,
        maxRadiusPx: Double,
    ): Double {
        val lowerBound = minRadiusPx.coerceAtLeast(0.1)
        val upperBound = max(maxRadiusPx, lowerBound)
        return buildList {
            stableRadiusPx?.let(::add)
            targetRadiusPx?.let(::add)
            addAll(cueCoreRadiusCandidates)
            add(fallbackRadiusPx)
        }
            .filter { it.isFinite() && it >= lowerBound && it <= upperBound }
            .maxOrNull()
            ?.coerceIn(lowerBound, upperBound)
            ?: fallbackRadiusPx.coerceIn(lowerBound, upperBound)
    }

    fun distance(first: Point, second: Point): Double {
        val deltaX = first.x - second.x
        val deltaY = first.y - second.y
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }

    private fun cueCandidateScore(candidate: CandidateObservation, expectedRadiusPx: Double): Double {
        val radiusScore = (1.0 - abs(candidate.estimatedRadiusPx / expectedRadiusPx - 1.0)).coerceIn(0.0, 1.0)
        val aspectScore = (1.0 - (candidate.effectiveAspectRatio - 1.0).coerceAtLeast(0.0) / 1.4).coerceIn(0.0, 1.0)
        val fillScore = ((candidate.effectiveFillRatio - 0.18) / 0.55).coerceIn(0.0, 1.0)
        val circularityScore = (candidate.effectiveCircularity / 0.55).coerceIn(0.0, 1.0)
        val expectedArea = PI * expectedRadiusPx * expectedRadiusPx
        val areaScore = (1.0 - abs(candidate.effectiveAreaPx / expectedArea - 0.78) / 0.78).coerceIn(0.0, 1.0)
        val guideScore = when {
            candidate.touchesCueStick -> 1.0
            candidate.touchesGuideLine -> 0.72
            else -> 0.0
        }
        val stableScore = candidate.distanceToLastStableCueBallPx?.let {
            (1.0 - it / max(24.0, expectedRadiusPx * 4.0)).coerceIn(0.0, 1.0)
        } ?: 0.0
        val originDistance = min(
            candidate.distanceToGuideOriginPx ?: Double.POSITIVE_INFINITY,
            candidate.distanceToPredictionLineOriginPx ?: Double.POSITIVE_INFINITY,
        )
        val originScore = if (originDistance.isFinite()) {
            (1.0 - originDistance / max(30.0, expectedRadiusPx * 5.0)).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val axisScore = candidate.distanceToCueStickAxisPx?.let {
            (1.0 - it / max(12.0, expectedRadiusPx * 2.0)).coerceIn(0.0, 1.0)
        } ?: 0.0
        return (
            radiusScore * 0.16 +
                aspectScore * 0.10 +
                fillScore * 0.09 +
                circularityScore * 0.11 +
                areaScore * 0.12 +
                guideScore * 0.18 +
                stableScore * 0.15 +
                originScore * 0.05 +
                axisScore * 0.04
            ).coerceIn(0.0, 1.0)
    }

    private fun isStrongAnchoredCue(review: CandidateReview): Boolean =
        review.valid &&
            review.cueCandidateScore >= MIN_STRONG_ANCHORED_CUE_SCORE &&
            review.observation.touchesGuideLine &&
            review.observation.touchesCueStick &&
            review.observation.source == "circular_core_from_attached_component"

    private fun matches(
        previousCenter: Point,
        previousRadius: Double,
        currentCenter: Point,
        currentRadius: Double,
    ): Boolean {
        val radiusRatio = currentRadius / previousRadius.coerceAtLeast(1.0)
        val tolerance = max(12.0, max(previousRadius, currentRadius) * 2.2)
        return radiusRatio in 0.64..1.56 && distance(previousCenter, currentCenter) <= tolerance
    }

    private fun blend(first: Point, second: Point, secondWeight: Double): Point = Point(
        x = first.x * (1.0 - secondWeight) + second.x * secondWeight,
        y = first.y * (1.0 - secondWeight) + second.y * secondWeight,
    )
}
