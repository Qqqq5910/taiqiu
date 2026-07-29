package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleObservation

data class AngleObserverBenchmarkSample(
    val schemaVersion: String = "angle_observer_sample_v1",
    val benchmarkRunId: String,
    val sceneId: String,
    val sampleIndex: Int,
    val angleBucket: String?,
    val captureIntervalMs: Long,
    val codeCommit: String?,
    val observerVersion: String,
    val angleAlgorithm: String,
    val screenshotScale: Double,
    val lineDetectorParamsHash: String?,
    val deviceModel: String? = null,
    val screenWidthPx: Int? = null,
    val screenHeightPx: Int? = null,
    val observation: GuideAngleObservation,
) {
    init {
        require(schemaVersion == SCHEMA_VERSION) { "schemaVersion must be $SCHEMA_VERSION" }
        require(benchmarkRunId.isNotBlank()) { "benchmarkRunId must not be blank" }
        require(sceneId.isNotBlank()) { "sceneId must not be blank" }
        require(sampleIndex >= 0) { "sampleIndex must be non-negative" }
        require(captureIntervalMs >= 0L) { "captureIntervalMs must be non-negative" }
        require(observerVersion.isNotBlank()) { "observerVersion must not be blank" }
        require(angleAlgorithm.isNotBlank()) { "angleAlgorithm must not be blank" }
        require(screenshotScale > 0.0) { "screenshotScale must be positive" }
        require(screenWidthPx == null || screenWidthPx > 0) { "screenWidthPx must be positive" }
        require(screenHeightPx == null || screenHeightPx > 0) { "screenHeightPx must be positive" }
    }

    companion object {
        const val SCHEMA_VERSION = "angle_observer_sample_v1"
    }
}
