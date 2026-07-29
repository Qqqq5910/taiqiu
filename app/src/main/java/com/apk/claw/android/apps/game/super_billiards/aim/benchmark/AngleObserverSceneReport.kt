package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleStatus

data class AngleObserverSceneReport(
    val sceneId: String,
    val angleBucket: String?,
    val totalSampleCount: Int,
    val rawAngleDetectedCount: Int,
    val orientationResolvedCount: Int,
    val validObservationCount: Int,
    val rawAngleDetectionRate: Double,
    val orientationResolutionRate: Double,
    val validObservationRate: Double,
    val circularMedianAngleDeg: Double?,
    val angleStdDeg: Double?,
    val p95DeviationDeg: Double?,
    val maxConsecutiveJumpDeg: Double?,
    val medianGuideLengthPx: Double?,
    val medianEstimatedResolutionDeg: Double?,
    val failureCounts: Map<GuideAngleStatus, Int>,
) {
    init {
        require(sceneId.isNotBlank()) { "sceneId must not be blank" }
        require(totalSampleCount >= 0) { "totalSampleCount must be non-negative" }
        require(rawAngleDetectedCount >= 0) { "rawAngleDetectedCount must be non-negative" }
        require(orientationResolvedCount >= 0) { "orientationResolvedCount must be non-negative" }
        require(validObservationCount >= 0) { "validObservationCount must be non-negative" }
        require(rawAngleDetectedCount <= totalSampleCount) { "rawAngleDetectedCount cannot exceed totalSampleCount" }
        require(orientationResolvedCount <= rawAngleDetectedCount) {
            "orientationResolvedCount cannot exceed rawAngleDetectedCount"
        }
        require(validObservationCount <= totalSampleCount) { "validObservationCount cannot exceed totalSampleCount" }
        require(rawAngleDetectionRate in 0.0..1.0) { "rawAngleDetectionRate must be in [0, 1]" }
        require(orientationResolutionRate in 0.0..1.0) { "orientationResolutionRate must be in [0, 1]" }
        require(validObservationRate in 0.0..1.0) { "validObservationRate must be in [0, 1]" }
        require(failureCounts.values.all { it >= 0 }) { "failureCounts must be non-negative" }
    }
}

data class AngleObserverBucketReport(
    val angleBucket: String,
    val sceneCount: Int,
    val totalSampleCount: Int,
    val overallRawAngleDetectionRate: Double,
    val overallOrientationResolutionRate: Double,
    val overallValidObservationRate: Double,
    val p50SceneStdDeg: Double?,
    val p95SceneStdDeg: Double?,
    val p50SceneP95DeviationDeg: Double?,
    val p95SceneP95DeviationDeg: Double?,
    val maximumFrameJumpDeg: Double?,
    val failureCounts: Map<GuideAngleStatus, Int>,
) {
    init {
        require(angleBucket.isNotBlank()) { "angleBucket must not be blank" }
        require(sceneCount >= 0) { "sceneCount must be non-negative" }
        require(totalSampleCount >= 0) { "totalSampleCount must be non-negative" }
        require(overallRawAngleDetectionRate in 0.0..1.0) { "overallRawAngleDetectionRate must be in [0, 1]" }
        require(overallOrientationResolutionRate in 0.0..1.0) {
            "overallOrientationResolutionRate must be in [0, 1]"
        }
        require(overallValidObservationRate in 0.0..1.0) { "overallValidObservationRate must be in [0, 1]" }
        require(failureCounts.values.all { it >= 0 }) { "failureCounts must be non-negative" }
    }
}
