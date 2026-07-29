package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object TrainingGreenTargetRecoveryMath {
    private const val MIN_BLUE_TABLE_RATIO = 0.55
    private const val MIN_BLUE_TO_GREEN_ONLY_RATIO = 6.0
    private const val MIN_COMPONENT_AREA_PX = 24
    private const val MIN_COMPONENT_SIDE_PX = 6
    private const val MAX_COMPONENT_SIDE_TABLE_RATIO = 0.09
    private const val MIN_MAX_COMPONENT_SIDE_PX = 14
    private const val MAX_MAX_COMPONENT_SIDE_PX = 28
    private const val MAX_COMPONENT_ASPECT_RATIO = 1.65
    private const val MIN_COMPONENT_FILL_RATIO = 0.32
    private const val DUPLICATE_RADIUS_MULTIPLIER = 1.65

    data class ComponentReview(
        val accepted: Boolean,
        val rejectReason: String?,
        val minSidePx: Int,
        val maxSidePx: Int,
        val maxAllowedSidePx: Int,
        val aspectRatio: Double,
    )

    fun isPredominantlyBlueTable(
        blueFeltPixelCount: Int,
        greenOnlyPixelCount: Int,
        tablePixelCount: Int,
    ): Boolean {
        if (blueFeltPixelCount <= 0 || tablePixelCount <= 0) return false
        val blueRatio = blueFeltPixelCount.toDouble() / tablePixelCount
        val blueToGreenOnlyRatio = blueFeltPixelCount.toDouble() / greenOnlyPixelCount.coerceAtLeast(1)
        return blueRatio >= MIN_BLUE_TABLE_RATIO && blueToGreenOnlyRatio >= MIN_BLUE_TO_GREEN_ONLY_RATIO
    }

    fun reviewComponent(
        areaPx: Int,
        boxWidthPx: Int,
        boxHeightPx: Int,
        fillRatio: Double,
        tableHeightPx: Int,
    ): ComponentReview {
        val minSide = min(boxWidthPx, boxHeightPx)
        val maxSide = max(boxWidthPx, boxHeightPx)
        val maxAllowedSide = maxAllowedSidePx(tableHeightPx)
        val aspectRatio = maxSide.toDouble() / minSide.coerceAtLeast(1)
        val rejectReason = when {
            areaPx < MIN_COMPONENT_AREA_PX -> "area_below_ball_band"
            minSide < MIN_COMPONENT_SIDE_PX -> "min_side_below_ball_band"
            maxSide > maxAllowedSide -> "max_side_above_ball_band"
            aspectRatio > MAX_COMPONENT_ASPECT_RATIO -> "elongated_green_component"
            !fillRatio.isFinite() || fillRatio < MIN_COMPONENT_FILL_RATIO -> "fill_below_ball_band"
            else -> null
        }
        return ComponentReview(
            accepted = rejectReason == null,
            rejectReason = rejectReason,
            minSidePx = minSide,
            maxSidePx = maxSide,
            maxAllowedSidePx = maxAllowedSide,
            aspectRatio = aspectRatio,
        )
    }

    fun isDuplicateOfExistingBall(
        candidateCenterX: Double,
        candidateCenterY: Double,
        candidateRadiusPx: Double,
        existingCenterX: Double,
        existingCenterY: Double,
        existingRadiusPx: Double,
    ): Boolean {
        val duplicateDistance = max(candidateRadiusPx, existingRadiusPx).coerceAtLeast(4.0) * DUPLICATE_RADIUS_MULTIPLIER
        return hypot(candidateCenterX - existingCenterX, candidateCenterY - existingCenterY) <= duplicateDistance
    }

    fun maxAllowedSidePx(tableHeightPx: Int): Int =
        (tableHeightPx * MAX_COMPONENT_SIDE_TABLE_RATIO).roundToInt()
            .coerceIn(MIN_MAX_COMPONENT_SIDE_PX, MAX_MAX_COMPONENT_SIDE_PX)
}
