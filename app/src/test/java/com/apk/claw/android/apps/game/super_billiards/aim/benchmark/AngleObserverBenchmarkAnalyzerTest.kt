package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleObservation
import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleObserverBenchmarkAnalyzerTest {
    @Test
    fun countsInvalidFramesWithFixedDenominators() {
        val samples = buildList {
            repeat(17) { index ->
                add(validSample(index = index, angleDeg = 42.0))
            }
            add(invalidSample(index = 17, status = GuideAngleStatus.LINE_NOT_FOUND, rawAngleDeg = null))
            add(
                invalidSample(
                    index = 18,
                    status = GuideAngleStatus.ORIENTATION_UNRESOLVED,
                    rawAngleDeg = 42.0,
                ),
            )
            add(
                invalidSample(
                    index = 19,
                    status = GuideAngleStatus.ORIENTATION_UNRESOLVED,
                    rawAngleDeg = 42.1,
                ),
            )
        }

        val report = AngleObserverBenchmarkAnalyzer.analyze(samples, generatedAtMs = 1000L)
        val sceneReport = report.sceneReports.single()

        assertEquals(20, sceneReport.totalSampleCount)
        assertEquals(19, sceneReport.rawAngleDetectedCount)
        assertEquals(17, sceneReport.orientationResolvedCount)
        assertEquals(17, sceneReport.validObservationCount)
        assertEquals(19.0 / 20.0, sceneReport.rawAngleDetectionRate, 1e-9)
        assertEquals(17.0 / 19.0, sceneReport.orientationResolutionRate, 1e-9)
        assertEquals(17.0 / 20.0, sceneReport.validObservationRate, 1e-9)
        assertEquals(1, sceneReport.failureCounts[GuideAngleStatus.LINE_NOT_FOUND])
        assertEquals(2, sceneReport.failureCounts[GuideAngleStatus.ORIENTATION_UNRESOLVED])
        assertFalse(report.gateA.passed)
    }

    @Test
    fun allInvalidSceneDoesNotInventZeroAngle() {
        val samples = (0 until 20).map { index ->
            invalidSample(index = index, status = GuideAngleStatus.LINE_NOT_FOUND, rawAngleDeg = null)
        }

        val report = AngleObserverBenchmarkAnalyzer.analyze(samples, generatedAtMs = 1000L)
        val sceneReport = report.sceneReports.single()

        assertNull(sceneReport.circularMedianAngleDeg)
        assertNull(sceneReport.angleStdDeg)
        assertNull(sceneReport.p95DeviationDeg)
        assertNull(sceneReport.maxConsecutiveJumpDeg)
        assertNull(report.p95SceneStdDeg)
        assertNull(report.p95SceneP95DeviationDeg)
        assertNull(report.maximumFrameJumpDeg)
        assertFalse(report.gateA.passed)
    }

    @Test
    fun stableScenesAreAnalyzedIndependently() {
        val firstSceneSamples = (0 until 20).map { index ->
            validSample(
                index = index,
                sceneId = "scene_left",
                angleBucket = "left",
                angleDeg = -100.0 + if (index % 2 == 0) 0.1 else -0.1,
            )
        }
        val secondSceneSamples = (0 until 20).map { index ->
            validSample(
                index = index,
                sceneId = "scene_right",
                angleBucket = "right",
                angleDeg = 100.0 + if (index % 2 == 0) 0.1 else -0.1,
            )
        }

        val report = AngleObserverBenchmarkAnalyzer.analyze(firstSceneSamples + secondSceneSamples, generatedAtMs = 1000L)

        assertEquals(2, report.sceneCount)
        assertTrue(report.p95SceneStdDeg ?: Double.MAX_VALUE <= 0.5)
        assertTrue(report.p95SceneP95DeviationDeg ?: Double.MAX_VALUE <= 0.8)
        assertTrue(report.maximumFrameJumpDeg ?: Double.MAX_VALUE <= 1.2)
        assertEquals(setOf("left", "right"), report.bucketReports.keys)
        assertTrue(report.gateA.passed)
    }

    private fun validSample(
        index: Int,
        sceneId: String = "scene",
        angleBucket: String? = "middle",
        angleDeg: Double,
    ): AngleObserverBenchmarkSample = AngleObserverBenchmarkSample(
        benchmarkRunId = "run",
        sceneId = sceneId,
        sampleIndex = index,
        angleBucket = angleBucket,
        captureIntervalMs = 120L,
        codeCommit = "commit",
        observerVersion = "legacy_adapter_v1",
        angleAlgorithm = "atan2(dy, dx)",
        screenshotScale = 1.0,
        lineDetectorParamsHash = "params",
        deviceModel = "device",
        screenWidthPx = 1080,
        screenHeightPx = 2400,
        observation = GuideAngleObservation.valid(
            frameId = "frame_$index",
            timestampMs = index.toLong(),
            rawAngleDeg = angleDeg,
            resolvedAngleDeg = angleDeg,
            orientationConfidence = 1.0,
            orientationMethod = "cue_ball_origin",
            guideLengthPx = 180.0,
            estimatedAngleResolutionDeg = 0.3,
            confidence = 1.0,
        ),
    )

    private fun invalidSample(
        index: Int,
        status: GuideAngleStatus,
        rawAngleDeg: Double?,
        sceneId: String = "scene",
    ): AngleObserverBenchmarkSample = AngleObserverBenchmarkSample(
        benchmarkRunId = "run",
        sceneId = sceneId,
        sampleIndex = index,
        angleBucket = "middle",
        captureIntervalMs = 120L,
        codeCommit = "commit",
        observerVersion = "legacy_adapter_v1",
        angleAlgorithm = "atan2(dy, dx)",
        screenshotScale = 1.0,
        lineDetectorParamsHash = "params",
        observation = GuideAngleObservation.invalid(
            frameId = "frame_$index",
            timestampMs = index.toLong(),
            status = status,
            rawAngleDeg = rawAngleDeg,
            orientationResolved = false,
            orientationConfidence = 0.0,
            confidence = 0.0,
        ),
    )
}
