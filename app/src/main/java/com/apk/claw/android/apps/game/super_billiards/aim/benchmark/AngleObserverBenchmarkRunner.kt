package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleObservation
import kotlinx.coroutines.delay

class AngleObserverBenchmarkRunner(
    private val observationProvider: suspend () -> GuideAngleObservation,
    private val sleeper: suspend (Long) -> Unit = { intervalMs -> delay(intervalMs) },
    private val enabled: Boolean = false,
) {
    suspend fun captureStaticScene(
        benchmarkRunId: String,
        sceneId: String,
        sampleCount: Int = 20,
        intervalMs: Long = 120L,
        angleBucket: String? = null,
        codeCommit: String? = null,
        observerVersion: String,
        angleAlgorithm: String,
        screenshotScale: Double = 1.0,
        lineDetectorParamsHash: String? = null,
        deviceModel: String? = null,
        screenWidthPx: Int? = null,
        screenHeightPx: Int? = null,
    ): List<AngleObserverBenchmarkSample> {
        check(enabled) { "AngleObserverBenchmarkRunner is disabled by default" }
        require(benchmarkRunId.isNotBlank()) { "benchmarkRunId must not be blank" }
        require(sceneId.isNotBlank()) { "sceneId must not be blank" }
        require(sampleCount > 0) { "sampleCount must be positive" }
        require(intervalMs >= 0L) { "intervalMs must be non-negative" }

        val samples = mutableListOf<AngleObserverBenchmarkSample>()
        repeat(sampleCount) { sampleIndex ->
            if (sampleIndex > 0 && intervalMs > 0L) {
                sleeper(intervalMs)
            }

            samples += AngleObserverBenchmarkSample(
                benchmarkRunId = benchmarkRunId,
                sceneId = sceneId,
                sampleIndex = sampleIndex,
                angleBucket = angleBucket,
                captureIntervalMs = intervalMs,
                codeCommit = codeCommit,
                observerVersion = observerVersion,
                angleAlgorithm = angleAlgorithm,
                screenshotScale = screenshotScale,
                lineDetectorParamsHash = lineDetectorParamsHash,
                deviceModel = deviceModel,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                observation = observationProvider(),
            )
        }

        return samples
    }
}
