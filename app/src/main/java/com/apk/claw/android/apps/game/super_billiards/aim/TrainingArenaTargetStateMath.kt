package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TrainingArenaTargetStateMath {
    const val MAX_STALE_LOCK_WAIT_STREAK = 2
    const val DEFAULT_SCREENSHOT_FAILURE_LIMIT = 4

    private const val MIN_STABLE_RADIUS_RATIO = 0.78
    private const val MAX_STABLE_RADIUS_RATIO = 1.34
    private const val SMALL_RACK_MAX_STABLE_RADIUS_RATIO = 1.50
    private const val MAX_STABLE_ASPECT_RATIO = 1.75
    private const val MIN_STABLE_FILL_RATIO = 0.24
    private const val RAW_HUD_COUNT_TOLERANCE = 2
    private const val MIN_GUIDE_RECOVERY_RADIUS_RATIO = 0.48
    private const val MAX_GUIDE_RECOVERY_RADIUS_RATIO = 1.55
    private const val MAX_GUIDE_RECOVERY_ASPECT_RATIO = 2.20
    private const val MAX_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_RADIUS_RATIO = 2.0
    private const val MAX_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_ASPECT_RATIO = 1.40
    private const val MIN_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_FILL_RATIO = 0.40

    data class Point(val x: Double, val y: Double)

    data class TargetObservation(
        val id: String,
        val center: Point,
        val radiusPx: Double,
        val boxWidthPx: Double,
        val boxHeightPx: Double,
        val fillRatio: Double,
        val countable: Boolean = true,
        val source: String = "unknown",
    )

    data class TargetRejection(
        val id: String,
        val reason: String,
        val radiusRatio: Double?,
        val aspectRatio: Double?,
        val center: Point,
        val fillRatio: Double,
        val source: String,
        val guideAssociated: Boolean,
        val temporallyTrustedGuideCluster: Boolean,
    )

    data class TargetSetReview(
        val robustRadiusPx: Double?,
        val stableTargetIds: List<String>,
        val guideRecoveredTargetIds: List<String>,
        val temporallyTrustedGuideClusterRecoveredTargetIds: List<String>,
        val rejectedTargets: List<TargetRejection>,
        val rawVisualTargetCount: Int,
        val hudTargetCount: Int?,
        val rawTargetSetExecutable: Boolean,
        val stableTargetCountCloseToHud: Boolean,
    )

    data class LockedTargetReview(
        val matchedTargetId: String?,
        val targetLockInStableSet: Boolean,
        val staleLockReset: Boolean,
        val status: String,
    )

    data class ControlTrainability(
        val aimControlTrainable: Boolean?,
        val candidateSelectionTrainable: Boolean?,
    )

    data class TrainingBoundarySignals(
        val keepCurrentDirectionFullPower: Boolean = false,
        val physicalInvalidFallback: Boolean = false,
        val staleLockReset: Boolean = false,
        val targetLockRejectedAsArtifact: Boolean = false,
        val targetLockPending: Boolean = false,
        val screenshotFailure: Boolean = false,
        val cuePerceptionFailure: Boolean = false,
        val cueTrackLost: Boolean = false,
        val targetPerceptionFailure: Boolean = false,
        val perceptionReset: Boolean = false,
        val stableActionableTimeout: Boolean = false,
    )

    fun appliesTo(gameMode: String): Boolean =
        gameMode.equals("8_ball_training_arena", ignoreCase = true) ||
            gameMode.equals("training_arena", ignoreCase = true)

    fun reviewStableTargets(
        rawVisualTargetCount: Int,
        hudTargetCount: Int?,
        targets: List<TargetObservation>,
        guideAssociatedTargetIds: Set<String> = emptySet(),
        temporallyTrustedGuideClusterTargetIds: Set<String> = emptySet(),
    ): TargetSetReview {
        val countableRadii = targets.filter { it.countable }.mapNotNull { target ->
            target.radiusPx.takeIf { it.isFinite() && it > 0.0 }
        }
        val validRadii = countableRadii.ifEmpty {
            targets.mapNotNull { target ->
                target.radiusPx.takeIf { it.isFinite() && it > 0.0 }
            }
        }
        val robustRadius = if (
            hudTargetCount != null &&
            hudTargetCount > 0 &&
            rawVisualTargetCount > hudTargetCount + RAW_HUD_COUNT_TOLERANCE &&
            validRadii.size >= hudTargetCount
        ) {
            median(validRadii.sortedDescending().take(hudTargetCount))
        } else {
            median(validRadii)
        }
        val rawTargetSetExecutable = hudTargetCount == null ||
            abs(rawVisualTargetCount - hudTargetCount) <= RAW_HUD_COUNT_TOLERANCE
        val maximumStableRadiusRatio = if (hudTargetCount in 1..2) {
            SMALL_RACK_MAX_STABLE_RADIUS_RATIO
        } else {
            MAX_STABLE_RADIUS_RATIO
        }
        val stableTargetIds = mutableListOf<String>()
        val guideRecoveredTargetIds = mutableListOf<String>()
        val temporallyTrustedGuideClusterRecoveredTargetIds = mutableListOf<String>()
        val rejectedTargets = mutableListOf<TargetRejection>()
        for (target in targets) {
            val radiusRatio = robustRadius?.takeIf { it > 0.0 }?.let { target.radiusPx / it }
            val minSide = min(target.boxWidthPx, target.boxHeightPx)
            val maxSide = max(target.boxWidthPx, target.boxHeightPx)
            val aspectRatio = minSide.takeIf { it > 0.0 }?.let { maxSide / it }
            val reason = when {
                !target.radiusPx.isFinite() || target.radiusPx <= 0.0 -> "invalid_radius"
                !target.countable -> "non_target_or_uncountable_blob"
                radiusRatio != null && radiusRatio < MIN_STABLE_RADIUS_RATIO -> "radius_below_stable_band"
                radiusRatio != null && radiusRatio > maximumStableRadiusRatio -> "radius_above_stable_band"
                aspectRatio == null || aspectRatio > MAX_STABLE_ASPECT_RATIO -> "elongated_prediction_or_cue_fragment"
                !target.fillRatio.isFinite() || target.fillRatio < MIN_STABLE_FILL_RATIO -> "sparse_prediction_or_collision_fragment"
                else -> null
            }
            val guideRecoverable = hudTargetCount != null &&
                target.id in guideAssociatedTargetIds &&
                radiusRatio != null &&
                radiusRatio in MIN_GUIDE_RECOVERY_RADIUS_RATIO..MAX_GUIDE_RECOVERY_RADIUS_RATIO &&
                aspectRatio != null &&
                aspectRatio <= MAX_GUIDE_RECOVERY_ASPECT_RATIO &&
                target.fillRatio.isFinite() &&
                target.fillRatio >= MIN_STABLE_FILL_RATIO &&
                reason in setOf(
                    "radius_below_stable_band",
                    "radius_above_stable_band",
                    "elongated_prediction_or_cue_fragment",
                    "non_target_or_uncountable_blob",
                )
            val temporallyTrustedGuideClusterRecoverable =
                target.id in guideAssociatedTargetIds &&
                    target.id in temporallyTrustedGuideClusterTargetIds &&
                    target.countable &&
                    radiusRatio != null &&
                    radiusRatio > MAX_GUIDE_RECOVERY_RADIUS_RATIO &&
                    radiusRatio <= MAX_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_RADIUS_RATIO &&
                    aspectRatio != null &&
                    aspectRatio <= MAX_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_ASPECT_RATIO &&
                    target.fillRatio.isFinite() &&
                    target.fillRatio >= MIN_TEMPORALLY_TRUSTED_GUIDE_CLUSTER_FILL_RATIO &&
                    reason == "radius_above_stable_band"
            if (reason == null || guideRecoverable || temporallyTrustedGuideClusterRecoverable) {
                stableTargetIds += target.id
                if (guideRecoverable || temporallyTrustedGuideClusterRecoverable) {
                    guideRecoveredTargetIds += target.id
                }
                if (temporallyTrustedGuideClusterRecoverable) {
                    temporallyTrustedGuideClusterRecoveredTargetIds += target.id
                }
            } else {
                rejectedTargets += TargetRejection(
                    id = target.id,
                    reason = reason,
                    radiusRatio = radiusRatio,
                    aspectRatio = aspectRatio,
                    center = target.center,
                    fillRatio = target.fillRatio,
                    source = target.source,
                    guideAssociated = target.id in guideAssociatedTargetIds,
                    temporallyTrustedGuideCluster = target.id in temporallyTrustedGuideClusterTargetIds,
                )
            }
        }
        val stableTargetCountCloseToHud = hudTargetCount == null ||
            abs(stableTargetIds.size - hudTargetCount) <= RAW_HUD_COUNT_TOLERANCE
        return TargetSetReview(
            robustRadiusPx = robustRadius,
            stableTargetIds = stableTargetIds,
            guideRecoveredTargetIds = guideRecoveredTargetIds,
            temporallyTrustedGuideClusterRecoveredTargetIds = temporallyTrustedGuideClusterRecoveredTargetIds,
            rejectedTargets = rejectedTargets,
            rawVisualTargetCount = rawVisualTargetCount,
            hudTargetCount = hudTargetCount,
            rawTargetSetExecutable = rawTargetSetExecutable,
            stableTargetCountCloseToHud = stableTargetCountCloseToHud,
        )
    }

    fun isTemporallyTrustedGuideTarget(
        currentGuideCenter: Point?,
        lockedCenter: Point?,
        pendingCenter: Point?,
        matchTolerancePx: Double,
        stableActionableFrame: Boolean,
    ): Boolean {
        if (
            currentGuideCenter == null ||
            !stableActionableFrame ||
            !matchTolerancePx.isFinite() ||
            matchTolerancePx <= 0.0
        ) {
            return false
        }
        return listOfNotNull(lockedCenter, pendingCenter).any { previousCenter ->
            distance(previousCenter, currentGuideCenter) <= matchTolerancePx
        }
    }

    fun reviewLockedTarget(
        lockedCenter: Point?,
        stableTargets: List<TargetObservation>,
        matchTolerancePx: Double,
    ): LockedTargetReview {
        if (lockedCenter == null) {
            return LockedTargetReview(null, false, false, "no_target_lock")
        }
        val matchedTarget = stableTargets
            .minByOrNull { distance(it.center, lockedCenter) }
            ?.takeIf { distance(it.center, lockedCenter) <= matchTolerancePx }
        return if (matchedTarget == null) {
            LockedTargetReview(null, false, true, "locked_target_not_found")
        } else {
            LockedTargetReview(matchedTarget.id, true, false, "locked_target_stable")
        }
    }

    fun pendingTargetConfirmed(
        pendingCenter: Point?,
        currentCenter: Point?,
        matchTolerancePx: Double,
    ): Boolean = pendingCenter != null && currentCenter != null &&
        distance(pendingCenter, currentCenter) <= matchTolerancePx

    fun pendingTargetMatchDuringGuideDropout(
        pendingCenter: Point?,
        stableTargets: List<TargetObservation>,
        matchTolerancePx: Double,
        currentStableGuideTargetPresent: Boolean,
        stableActionableFrame: Boolean,
    ): String? {
        if (pendingCenter == null || currentStableGuideTargetPresent || !stableActionableFrame) return null
        return reviewLockedTarget(
            lockedCenter = pendingCenter,
            stableTargets = stableTargets,
            matchTolerancePx = matchTolerancePx,
        ).matchedTargetId
    }

    fun shouldBootstrapGeometryTarget(
        currentTargetPresent: Boolean,
        lockedTargetPresent: Boolean,
        pendingTargetPresent: Boolean,
        rawTargetSetExecutable: Boolean,
        stableTargetCountCloseToHud: Boolean = false,
        stableTargetCount: Int,
    ): Boolean =
        !currentTargetPresent &&
            !lockedTargetPresent &&
            !pendingTargetPresent &&
            (rawTargetSetExecutable || stableTargetCountCloseToHud) &&
            stableTargetCount > 0

    fun isGuideSearchCueCoreCandidate(
        source: String,
        selectedAsStableCueBall: Boolean,
        touchesTableEdge: Boolean,
        radiusRatio: Double,
        effectiveAspectRatio: Double,
        effectiveFillRatio: Double,
        distanceToCueBallPx: Double,
        minimumTargetDistancePx: Double,
    ): Boolean = source == "circular_core_from_attached_component" &&
        !selectedAsStableCueBall &&
        !touchesTableEdge &&
        radiusRatio.isFinite() &&
        radiusRatio in MIN_GUIDE_RECOVERY_RADIUS_RATIO..MAX_GUIDE_RECOVERY_RADIUS_RATIO &&
        effectiveAspectRatio.isFinite() &&
        effectiveAspectRatio <= MAX_GUIDE_RECOVERY_ASPECT_RATIO &&
        effectiveFillRatio.isFinite() &&
        effectiveFillRatio >= MIN_STABLE_FILL_RATIO &&
        distanceToCueBallPx.isFinite() &&
        distanceToCueBallPx > minimumTargetDistancePx

    fun isStaleLockStatus(status: String?): Boolean = when (status?.trim()?.lowercase()) {
        "locked_target_not_found",
        "locked_target_not_in_stable_set",
        "locked_target_unstable",
        "locked_target_guide_missing_or_mismatch",
        "active_turn_no_action",
        "stale_target_lock" -> true
        else -> false
    }

    fun nextStaleLockWaitStreak(previousStreak: Int, status: String?): Int =
        if (isStaleLockStatus(status)) {
            (previousStreak + 1).coerceAtMost(MAX_STALE_LOCK_WAIT_STREAK)
        } else {
            0
        }

    fun shouldResetStaleLock(status: String?, staleWaitStreak: Int): Boolean = when (status?.trim()?.lowercase()) {
        "locked_target_not_found", "locked_target_not_in_stable_set", "stale_target_lock" -> true
        else -> isStaleLockStatus(status) && staleWaitStreak >= MAX_STALE_LOCK_WAIT_STREAK
    }

    fun shouldStopAfterScreenshotFailure(
        consecutiveFailureCount: Int,
        limit: Int = DEFAULT_SCREENSHOT_FAILURE_LIMIT,
    ): Boolean = limit > 0 && consecutiveFailureCount >= limit

    fun controlTrainability(
        trainingArenaMode: Boolean,
        signals: TrainingBoundarySignals,
    ): ControlTrainability {
        if (!trainingArenaMode) return ControlTrainability(null, null)
        val notTrainable = signals.keepCurrentDirectionFullPower ||
            signals.physicalInvalidFallback ||
            signals.staleLockReset ||
            signals.targetLockRejectedAsArtifact ||
            signals.targetLockPending ||
            signals.screenshotFailure ||
            signals.cuePerceptionFailure ||
            signals.cueTrackLost ||
            signals.targetPerceptionFailure ||
            signals.perceptionReset ||
            signals.stableActionableTimeout
        return if (notTrainable) ControlTrainability(false, false) else ControlTrainability(null, null)
    }

    private fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2.0
    }

    private fun distance(first: Point, second: Point): Double {
        val deltaX = first.x - second.x
        val deltaY = first.y - second.y
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }
}
