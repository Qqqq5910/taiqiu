package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleStatus

data class AngleObserverBenchmarkReport(
    val schemaVersion: String = "angle_observer_report_v1",
    val benchmarkRunId: String,
    val generatedAtMs: Long,
    val sceneCount: Int,
    val totalSampleCount: Int,
    val codeCommits: List<String>,
    val observerVersions: List<String>,
    val angleAlgorithms: List<String>,
    val screenshotScales: List<Double>,
    val lineDetectorParamsHashes: List<String>,
    val deviceModels: List<String>,
    val screenSizes: List<String>,
    val captureIntervalsMs: List<Long>,
    val overallRawAngleDetectionRate: Double,
    val overallOrientationResolutionRate: Double,
    val overallValidObservationRate: Double,
    val p50SceneStdDeg: Double?,
    val p95SceneStdDeg: Double?,
    val p50SceneP95DeviationDeg: Double?,
    val p95SceneP95DeviationDeg: Double?,
    val maximumFrameJumpDeg: Double?,
    val failureCounts: Map<GuideAngleStatus, Int>,
    val bucketReports: Map<String, AngleObserverBucketReport>,
    val sceneReports: List<AngleObserverSceneReport>,
    val gateA: AngleObserverGateAResult,
) {
    init {
        require(schemaVersion == SCHEMA_VERSION) { "schemaVersion must be $SCHEMA_VERSION" }
        require(benchmarkRunId.isNotBlank()) { "benchmarkRunId must not be blank" }
        require(generatedAtMs >= 0L) { "generatedAtMs must be non-negative" }
        require(sceneCount >= 0) { "sceneCount must be non-negative" }
        require(totalSampleCount >= 0) { "totalSampleCount must be non-negative" }
        require(overallRawAngleDetectionRate in 0.0..1.0) { "overallRawAngleDetectionRate must be in [0, 1]" }
        require(overallOrientationResolutionRate in 0.0..1.0) {
            "overallOrientationResolutionRate must be in [0, 1]"
        }
        require(overallValidObservationRate in 0.0..1.0) { "overallValidObservationRate must be in [0, 1]" }
        require(sceneReports.size == sceneCount) { "sceneReports size must match sceneCount" }
        require(sceneReports.sumOf { it.totalSampleCount } == totalSampleCount) {
            "sceneReports sample counts must match totalSampleCount"
        }
        require(failureCounts.values.all { it >= 0 }) { "failureCounts must be non-negative" }
    }

    companion object {
        const val SCHEMA_VERSION = "angle_observer_report_v1"
    }
}
