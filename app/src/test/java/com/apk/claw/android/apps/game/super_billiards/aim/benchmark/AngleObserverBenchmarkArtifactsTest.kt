package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleObservation
import java.nio.file.Files
import kotlin.io.path.deleteIfExists
import org.junit.Assert.assertTrue
import org.junit.Test

class AngleObserverBenchmarkArtifactsTest {
    @Test
    fun writesSamplesJsonReportJsonAndMarkdown() {
        val outputDir = Files.createTempDirectory("angle-observer-artifacts").toFile()
        val samples = (0 until 15).map { index -> validSample(index) }
        val report = AngleObserverBenchmarkAnalyzer.analyze(samples, generatedAtMs = 1000L)

        try {
            val paths = AngleObserverBenchmarkArtifacts.writeToDirectory(
                outputDir = outputDir,
                samples = samples,
                report = report,
            )

            assertTrue(paths.samplesJsonlPath.endsWith("samples.jsonl"))
            assertTrue(paths.reportJsonPath.endsWith("report.json"))
            assertTrue(paths.reportMarkdownPath.endsWith("report.md"))
            assertTrue(outputDir.resolve("samples.jsonl").readText().contains("angle_observer_sample_v1"))
            assertTrue(outputDir.resolve("report.json").readText().contains("angle_observer_report_v1"))
            assertTrue(outputDir.resolve("report.md").readText().contains("gate_a_passed: true"))
        } finally {
            outputDir.deleteRecursively()
            outputDir.toPath().deleteIfExists()
        }
    }

    private fun validSample(index: Int): AngleObserverBenchmarkSample = AngleObserverBenchmarkSample(
        benchmarkRunId = "run",
        sceneId = "scene",
        sampleIndex = index,
        angleBucket = "middle",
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
            rawAngleDeg = 42.0,
            resolvedAngleDeg = 42.0,
            orientationConfidence = 1.0,
            orientationMethod = "cue_ball_origin",
            guideLengthPx = 180.0,
            estimatedAngleResolutionDeg = 0.3,
            confidence = 1.0,
        ),
    )
}
