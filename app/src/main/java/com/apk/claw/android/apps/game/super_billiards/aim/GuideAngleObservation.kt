package com.apk.claw.android.apps.game.super_billiards.aim

/**
 * Immutable contract for one prediction-line angle observation.
 *
 * Coordinate convention:
 * - +x points right on screen.
 * - +y points down on screen.
 * - Angle is calculated using atan2(dy, dx).
 * - Positive angle means clockwise rotation on screen.
 * - Resolved angles use the range [-180, 180).
 *
 * This class describes one observation only. Temporal stability is evaluated by
 * a separate benchmark/aggregator.
 */
data class GuideAngleObservation(
    val frameId: String,
    val timestampMs: Long,
    val rawAngleDeg: Double?,
    val resolvedAngleDeg: Double?,
    val orientationResolved: Boolean,
    val orientationConfidence: Double,
    val orientationMethod: String?,
    val cueBallCenterX: Double?,
    val cueBallCenterY: Double?,
    val lineStartX: Double?,
    val lineStartY: Double?,
    val lineEndX: Double?,
    val lineEndY: Double?,
    val guideLengthPx: Double?,
    val estimatedAngleResolutionDeg: Double?,
    val confidence: Double,
    val status: GuideAngleStatus,
) {
    init {
        require(frameId.isNotBlank()) { "frameId must not be blank" }
        require(timestampMs >= 0L) { "timestampMs must be non-negative" }
        require(orientationConfidence in 0.0..1.0) { "orientationConfidence must be in [0, 1]" }
        require(confidence in 0.0..1.0) { "confidence must be in [0, 1]" }
        require(guideLengthPx == null || guideLengthPx >= 0.0) { "guideLengthPx must be non-negative" }
        require(estimatedAngleResolutionDeg == null || estimatedAngleResolutionDeg >= 0.0) {
            "estimatedAngleResolutionDeg must be non-negative"
        }

        if (status == GuideAngleStatus.VALID) {
            require(orientationResolved) { "VALID observation must have resolved orientation" }
            require(resolvedAngleDeg != null) { "VALID observation must have resolvedAngleDeg" }
            require(resolvedAngleDeg >= -180.0 && resolvedAngleDeg < 180.0) {
                "resolvedAngleDeg must be normalized to [-180, 180)"
            }
        }

        if (!orientationResolved) {
            require(status != GuideAngleStatus.VALID) { "Unresolved orientation cannot have VALID status" }
        }
    }

    /**
     * Structural eligibility only. Confidence thresholds and temporal stability
     * are evaluated elsewhere.
     */
    val usableForTransition: Boolean
        get() = status == GuideAngleStatus.VALID && orientationResolved && resolvedAngleDeg != null

    companion object {
        fun valid(
            frameId: String,
            timestampMs: Long,
            rawAngleDeg: Double?,
            resolvedAngleDeg: Double,
            orientationConfidence: Double,
            orientationMethod: String,
            cueBallCenterX: Double? = null,
            cueBallCenterY: Double? = null,
            lineStartX: Double? = null,
            lineStartY: Double? = null,
            lineEndX: Double? = null,
            lineEndY: Double? = null,
            guideLengthPx: Double? = null,
            estimatedAngleResolutionDeg: Double? = null,
            confidence: Double,
        ): GuideAngleObservation = GuideAngleObservation(
            frameId = frameId,
            timestampMs = timestampMs,
            rawAngleDeg = rawAngleDeg,
            resolvedAngleDeg = AngleMath.normalizeDeg(resolvedAngleDeg),
            orientationResolved = true,
            orientationConfidence = orientationConfidence,
            orientationMethod = orientationMethod,
            cueBallCenterX = cueBallCenterX,
            cueBallCenterY = cueBallCenterY,
            lineStartX = lineStartX,
            lineStartY = lineStartY,
            lineEndX = lineEndX,
            lineEndY = lineEndY,
            guideLengthPx = guideLengthPx,
            estimatedAngleResolutionDeg = estimatedAngleResolutionDeg,
            confidence = confidence,
            status = GuideAngleStatus.VALID,
        )

        fun invalid(
            frameId: String,
            timestampMs: Long,
            status: GuideAngleStatus,
            rawAngleDeg: Double? = null,
            orientationResolved: Boolean = false,
            orientationConfidence: Double = 0.0,
            orientationMethod: String? = null,
            cueBallCenterX: Double? = null,
            cueBallCenterY: Double? = null,
            lineStartX: Double? = null,
            lineStartY: Double? = null,
            lineEndX: Double? = null,
            lineEndY: Double? = null,
            guideLengthPx: Double? = null,
            estimatedAngleResolutionDeg: Double? = null,
            confidence: Double = 0.0,
        ): GuideAngleObservation {
            require(status != GuideAngleStatus.VALID) { "Use valid() to create VALID observations" }

            return GuideAngleObservation(
                frameId = frameId,
                timestampMs = timestampMs,
                rawAngleDeg = rawAngleDeg,
                resolvedAngleDeg = null,
                orientationResolved = orientationResolved,
                orientationConfidence = orientationConfidence,
                orientationMethod = orientationMethod,
                cueBallCenterX = cueBallCenterX,
                cueBallCenterY = cueBallCenterY,
                lineStartX = lineStartX,
                lineStartY = lineStartY,
                lineEndX = lineEndX,
                lineEndY = lineEndY,
                guideLengthPx = guideLengthPx,
                estimatedAngleResolutionDeg = estimatedAngleResolutionDeg,
                confidence = confidence,
                status = status,
            )
        }
    }
}
