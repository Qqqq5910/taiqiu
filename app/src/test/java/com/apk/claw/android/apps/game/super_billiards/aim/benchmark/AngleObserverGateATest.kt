package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleObserverGateATest {
    @Test
    fun exactThresholdsPass() {
        val result = AngleObserverGateA.evaluate(thresholdReport())

        assertTrue(result.passed)
        assertTrue(result.failedConditions.isEmpty())
    }

    @Test
    fun valuesJustOutsideThresholdsFail() {
        assertFailedCondition(
            report = thresholdReport(overallValidObservationRate = 0.949999),
            failedCondition = "overall_valid_observation_rate_below_0.95",
        )
        assertFailedCondition(
            report = thresholdReport(overallOrientationResolutionRate = 0.979999),
            failedCondition = "overall_orientation_resolution_rate_below_0.98",
        )
        assertFailedCondition(
            report = thresholdReport(p95SceneStdDeg = 0.500001),
            failedCondition = "p95_scene_std_deg_missing_or_above_0.5",
        )
        assertFailedCondition(
            report = thresholdReport(p95SceneP95DeviationDeg = 0.800001),
            failedCondition = "p95_scene_p95_deviation_deg_missing_or_above_0.8",
        )
        assertFailedCondition(
            report = thresholdReport(maximumFrameJumpDeg = 1.200001),
            failedCondition = "maximum_frame_jump_deg_missing_or_above_1.2",
        )
        assertFailedCondition(
            report = thresholdReport(validObservationCount = 14),
            failedCondition = "scene_valid_observation_count_below_15",
        )
    }

    @Test
    fun missingAngleMetricsFail() {
        val result = AngleObserverGateA.evaluate(
            thresholdReport(
                p95SceneStdDeg = null,
                p95SceneP95DeviationDeg = null,
                maximumFrameJumpDeg = null,
            ),
        )

        assertFalse(result.passed)
        assertTrue(result.failedConditions.contains("p95_scene_std_deg_missing_or_above_0.5"))
        assertTrue(result.failedConditions.contains("p95_scene_p95_deviation_deg_missing_or_above_0.8"))
        assertTrue(result.failedConditions.contains("maximum_frame_jump_deg_missing_or_above_1.2"))
    }

    private fun assertFailedCondition(
        report: AngleObserverBenchmarkReport,
        failedCondition: String,
    ) {
        val result = AngleObserverGateA.evaluate(report)

        assertFalse(result.passed)
        assertTrue(result.failedConditions.contains(failedCondition))
    }

    private fun thresholdReport(
        overallValidObservationRate: Double = 0.95,
        overallOrientationResolutionRate: Double = 0.98,
        p95SceneStdDeg: Double? = 0.5,
        p95SceneP95DeviationDeg: Double? = 0.8,
        maximumFrameJumpDeg: Double? = 1.2,
        validObservationCount: Int = 15,
    ): AngleObserverBenchmarkReport {
        val sceneReport = AngleObserverSceneReport(
            sceneId = "scene",
            angleBucket = "middle",
            totalSampleCount = 15,
            rawAngleDetectedCount = 15,
            orientationResolvedCount = 15,
            validObservationCount = validObservationCount,
            rawAngleDetectionRate = 1.0,
            orientationResolutionRate = 1.0,
            validObservationRate = validObservationCount / 15.0,
            circularMedianAngleDeg = 42.0,
            angleStdDeg = p95SceneStdDeg,
            p95DeviationDeg = p95SceneP95DeviationDeg,
            maxConsecutiveJumpDeg = maximumFrameJumpDeg,
            medianGuideLengthPx = 180.0,
            medianEstimatedResolutionDeg = 0.3,
            failureCounts = emptyMap(),
        )
        val placeholderGate = AngleObserverGateAResult.notEvaluated(
            overallValidObservationRate = overallValidObservationRate,
            overallOrientationResolutionRate = overallOrientationResolutionRate,
            p95SceneStdDeg = p95SceneStdDeg,
            p95SceneDeviationDeg = p95SceneP95DeviationDeg,
            maximumFrameJumpDeg = maximumFrameJumpDeg,
            insufficientSceneIds = emptyList(),
        )

        return AngleObserverBenchmarkReport(
            benchmarkRunId = "run",
            generatedAtMs = 1000L,
            sceneCount = 1,
            totalSampleCount = 15,
            codeCommits = listOf("commit"),
            observerVersions = listOf("legacy_adapter_v1"),
            angleAlgorithms = listOf("atan2(dy, dx)"),
            screenshotScales = listOf(1.0),
            lineDetectorParamsHashes = listOf("params"),
            deviceModels = listOf("device"),
            screenSizes = listOf("1080x2400"),
            captureIntervalsMs = listOf(120L),
            overallRawAngleDetectionRate = 1.0,
            overallOrientationResolutionRate = overallOrientationResolutionRate,
            overallValidObservationRate = overallValidObservationRate,
            p50SceneStdDeg = p95SceneStdDeg,
            p95SceneStdDeg = p95SceneStdDeg,
            p50SceneP95DeviationDeg = p95SceneP95DeviationDeg,
            p95SceneP95DeviationDeg = p95SceneP95DeviationDeg,
            maximumFrameJumpDeg = maximumFrameJumpDeg,
            failureCounts = emptyMap(),
            bucketReports = emptyMap(),
            sceneReports = listOf(sceneReport),
            gateA = placeholderGate,
        )
    }
}
