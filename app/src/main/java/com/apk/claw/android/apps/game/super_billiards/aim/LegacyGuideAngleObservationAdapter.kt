package com.apk.claw.android.apps.game.super_billiards.aim

/**
 * Adapts existing guide-line detection output to the GuideAngleObservation
 * contract without introducing new detection or aiming logic.
 */
object LegacyGuideAngleObservationAdapter {
    data class LegacyResult(
        val angleDeg: Double?,
        val confidence: Double,
        val rawAngleDeg: Double? = null,
        val resolvedAngleDeg: Double? = null,
        val cueBallCenterX: Double? = null,
        val cueBallCenterY: Double? = null,
        val lineStartX: Double? = null,
        val lineStartY: Double? = null,
        val lineEndX: Double? = null,
        val lineEndY: Double? = null,
        val guideLengthPx: Double? = null,
        val estimatedAngleResolutionDeg: Double? = null,
        val orientationResolved: Boolean = false,
        val orientationConfidence: Double = 0.0,
        val orientationMethod: String? = null,
        val failureStatus: GuideAngleStatus? = null,
    )

    fun adapt(
        frameId: String,
        timestampMs: Long,
        legacy: LegacyResult,
    ): GuideAngleObservation {
        val failureStatus = legacy.failureStatus
        val rawAngleDeg = legacy.rawAngleDeg ?: legacy.angleDeg
        val resolvedAngleDeg = legacy.resolvedAngleDeg ?: legacy.angleDeg

        if (failureStatus != null) {
            require(failureStatus != GuideAngleStatus.VALID)

            return GuideAngleObservation.invalid(
                frameId = frameId,
                timestampMs = timestampMs,
                status = failureStatus,
                rawAngleDeg = rawAngleDeg,
                orientationResolved = legacy.orientationResolved,
                orientationConfidence = legacy.orientationConfidence,
                orientationMethod = legacy.orientationMethod,
                cueBallCenterX = legacy.cueBallCenterX,
                cueBallCenterY = legacy.cueBallCenterY,
                lineStartX = legacy.lineStartX,
                lineStartY = legacy.lineStartY,
                lineEndX = legacy.lineEndX,
                lineEndY = legacy.lineEndY,
                guideLengthPx = legacy.guideLengthPx,
                estimatedAngleResolutionDeg = legacy.estimatedAngleResolutionDeg,
                confidence = legacy.confidence,
            )
        }

        if (resolvedAngleDeg == null) {
            return GuideAngleObservation.invalid(
                frameId = frameId,
                timestampMs = timestampMs,
                status = GuideAngleStatus.LINE_NOT_FOUND,
                confidence = legacy.confidence,
            )
        }

        if (!legacy.orientationResolved) {
            return GuideAngleObservation.invalid(
                frameId = frameId,
                timestampMs = timestampMs,
                status = GuideAngleStatus.ORIENTATION_UNRESOLVED,
                rawAngleDeg = rawAngleDeg,
                orientationResolved = false,
                orientationConfidence = legacy.orientationConfidence,
                orientationMethod = legacy.orientationMethod,
                cueBallCenterX = legacy.cueBallCenterX,
                cueBallCenterY = legacy.cueBallCenterY,
                lineStartX = legacy.lineStartX,
                lineStartY = legacy.lineStartY,
                lineEndX = legacy.lineEndX,
                lineEndY = legacy.lineEndY,
                guideLengthPx = legacy.guideLengthPx,
                estimatedAngleResolutionDeg = legacy.estimatedAngleResolutionDeg,
                confidence = legacy.confidence,
            )
        }

        return GuideAngleObservation.valid(
            frameId = frameId,
            timestampMs = timestampMs,
            rawAngleDeg = rawAngleDeg,
            resolvedAngleDeg = resolvedAngleDeg,
            orientationConfidence = legacy.orientationConfidence,
            orientationMethod = legacy.orientationMethod ?: "existing_geometry_confirmation",
            cueBallCenterX = legacy.cueBallCenterX,
            cueBallCenterY = legacy.cueBallCenterY,
            lineStartX = legacy.lineStartX,
            lineStartY = legacy.lineStartY,
            lineEndX = legacy.lineEndX,
            lineEndY = legacy.lineEndY,
            guideLengthPx = legacy.guideLengthPx,
            estimatedAngleResolutionDeg = legacy.estimatedAngleResolutionDeg,
            confidence = legacy.confidence,
        )
    }
}
