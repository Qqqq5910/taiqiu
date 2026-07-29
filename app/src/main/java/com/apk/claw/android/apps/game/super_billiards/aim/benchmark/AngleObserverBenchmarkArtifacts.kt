package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.google.gson.GsonBuilder
import java.io.File
import java.util.Locale

data class AngleObserverBenchmarkArtifactPaths(
    val samplesJsonlPath: String,
    val reportJsonPath: String,
    val reportMarkdownPath: String,
)

object AngleObserverBenchmarkArtifacts {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun samplesJsonLines(samples: List<AngleObserverBenchmarkSample>): String {
        if (samples.isEmpty()) return ""

        return samples.joinToString(separator = System.lineSeparator()) { sample ->
            gson.toJson(sample)
        } + System.lineSeparator()
    }

    fun reportJson(report: AngleObserverBenchmarkReport): String = gson.toJson(report)

    fun reportMarkdown(report: AngleObserverBenchmarkReport): String = buildString {
        appendLine("# Angle Observer Benchmark Report")
        appendLine()
        appendLine("- benchmark_run_id: ${report.benchmarkRunId}")
        appendLine("- generated_at_ms: ${report.generatedAtMs}")
        appendLine("- gate_a_passed: ${report.gateA.passed}")
        appendLine("- failed_conditions: ${report.gateA.failedConditions.joinToString()}")
        appendLine("- scene_count: ${report.sceneCount}")
        appendLine("- total_sample_count: ${report.totalSampleCount}")
        appendLine("- overall_raw_angle_detection_rate: ${report.overallRawAngleDetectionRate.formatMetric()}")
        appendLine("- overall_orientation_resolution_rate: ${report.overallOrientationResolutionRate.formatMetric()}")
        appendLine("- overall_valid_observation_rate: ${report.overallValidObservationRate.formatMetric()}")
        appendLine("- p95_scene_std_deg: ${report.p95SceneStdDeg.formatNullableMetric()}")
        appendLine("- p95_scene_p95_deviation_deg: ${report.p95SceneP95DeviationDeg.formatNullableMetric()}")
        appendLine("- maximum_frame_jump_deg: ${report.maximumFrameJumpDeg.formatNullableMetric()}")
        appendLine("- code_commits: ${report.codeCommits.joinToString()}")
        appendLine("- observer_versions: ${report.observerVersions.joinToString()}")
        appendLine("- angle_algorithms: ${report.angleAlgorithms.joinToString()}")
        appendLine("- screenshot_scales: ${report.screenshotScales.joinToString()}")
        appendLine("- line_detector_params_hashes: ${report.lineDetectorParamsHashes.joinToString()}")
        appendLine("- device_models: ${report.deviceModels.joinToString()}")
        appendLine("- screen_sizes: ${report.screenSizes.joinToString()}")
        appendLine("- capture_intervals_ms: ${report.captureIntervalsMs.joinToString()}")
        appendLine()
        appendLine("| scene_id | bucket | valid_rate | std_deg | p95_dev_deg | max_jump_deg | valid_count | total |")
        appendLine("|---|---|---:|---:|---:|---:|---:|---:|")
        report.sceneReports.forEach { sceneReport ->
            appendLine(
                "| ${sceneReport.sceneId} | ${sceneReport.angleBucket ?: ""} | " +
                    "${sceneReport.validObservationRate.formatMetric()} | " +
                    "${sceneReport.angleStdDeg.formatNullableMetric()} | " +
                    "${sceneReport.p95DeviationDeg.formatNullableMetric()} | " +
                    "${sceneReport.maxConsecutiveJumpDeg.formatNullableMetric()} | " +
                    "${sceneReport.validObservationCount} | ${sceneReport.totalSampleCount} |",
            )
        }
    }

    fun writeToDirectory(
        outputDir: File,
        samples: List<AngleObserverBenchmarkSample>,
        report: AngleObserverBenchmarkReport,
    ): AngleObserverBenchmarkArtifactPaths {
        if (!outputDir.exists()) {
            require(outputDir.mkdirs()) { "Failed to create outputDir: ${outputDir.absolutePath}" }
        }
        require(outputDir.isDirectory) { "outputDir must be a directory: ${outputDir.absolutePath}" }

        val samplesJsonl = outputDir.resolve("samples.jsonl")
        val reportJson = outputDir.resolve("report.json")
        val reportMarkdown = outputDir.resolve("report.md")

        samplesJsonl.writeText(samplesJsonLines(samples), Charsets.UTF_8)
        reportJson.writeText(reportJson(report), Charsets.UTF_8)
        reportMarkdown.writeText(reportMarkdown(report), Charsets.UTF_8)

        return AngleObserverBenchmarkArtifactPaths(
            samplesJsonlPath = samplesJsonl.absolutePath,
            reportJsonPath = reportJson.absolutePath,
            reportMarkdownPath = reportMarkdown.absolutePath,
        )
    }

    private fun Double.formatMetric(): String = String.format(Locale.US, "%.4f", this)

    private fun Double?.formatNullableMetric(): String = this?.formatMetric() ?: "n/a"
}
