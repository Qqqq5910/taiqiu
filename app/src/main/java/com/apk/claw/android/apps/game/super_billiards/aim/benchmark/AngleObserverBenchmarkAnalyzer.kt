package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.GuideAngleStatus

object AngleObserverBenchmarkAnalyzer {
    fun analyze(
        samples: List<AngleObserverBenchmarkSample>,
        generatedAtMs: Long = System.currentTimeMillis(),
    ): AngleObserverBenchmarkReport {
        require(samples.isNotEmpty()) { "samples must not be empty" }
        require(generatedAtMs >= 0L) { "generatedAtMs must be non-negative" }

        val benchmarkRunId = samples.first().benchmarkRunId
        require(samples.all { it.benchmarkRunId == benchmarkRunId }) { "samples must share one benchmarkRunId" }

        val sceneReports = samples
            .groupBy { it.sceneId }
            .toSortedMap()
            .map { (_, sceneSamples) -> analyzeScene(sceneSamples) }
        val totalSampleCount = samples.size
        val rawAngleDetectedCount = sceneReports.sumOf { it.rawAngleDetectedCount }
        val orientationResolvedCount = sceneReports.sumOf { it.orientationResolvedCount }
        val validObservationCount = sceneReports.sumOf { it.validObservationCount }
        val p50SceneStdDeg = percentileOrNull(
            values = sceneReports.mapNotNull { it.angleStdDeg },
            percentile = 0.50,
        )
        val p95SceneStdDeg = percentileOrNull(
            values = sceneReports.mapNotNull { it.angleStdDeg },
            percentile = 0.95,
        )
        val p50SceneP95DeviationDeg = percentileOrNull(
            values = sceneReports.mapNotNull { it.p95DeviationDeg },
            percentile = 0.50,
        )
        val p95SceneP95DeviationDeg = percentileOrNull(
            values = sceneReports.mapNotNull { it.p95DeviationDeg },
            percentile = 0.95,
        )
        val maximumFrameJumpDeg = sceneReports.mapNotNull { it.maxConsecutiveJumpDeg }.maxOrNull()
        val failureCounts = mergeFailureCounts(sceneReports)
        val insufficientSceneIds = sceneReports
            .filter { it.validObservationCount < AngleObserverGateA.MIN_VALID_OBSERVATIONS_PER_SCENE }
            .map { it.sceneId }

        val unevaluatedGate = AngleObserverGateAResult.notEvaluated(
            overallValidObservationRate = rate(validObservationCount, totalSampleCount),
            overallOrientationResolutionRate = rate(orientationResolvedCount, rawAngleDetectedCount),
            p95SceneStdDeg = p95SceneStdDeg,
            p95SceneDeviationDeg = p95SceneP95DeviationDeg,
            maximumFrameJumpDeg = maximumFrameJumpDeg,
            insufficientSceneIds = insufficientSceneIds,
        )
        val report = AngleObserverBenchmarkReport(
            benchmarkRunId = benchmarkRunId,
            generatedAtMs = generatedAtMs,
            sceneCount = sceneReports.size,
            totalSampleCount = totalSampleCount,
            codeCommits = sortedDistinct(samples.mapNotNull { it.codeCommit }),
            observerVersions = sortedDistinct(samples.map { it.observerVersion }),
            angleAlgorithms = sortedDistinct(samples.map { it.angleAlgorithm }),
            screenshotScales = samples.map { it.screenshotScale }.distinct().sorted(),
            lineDetectorParamsHashes = sortedDistinct(samples.mapNotNull { it.lineDetectorParamsHash }),
            deviceModels = sortedDistinct(samples.mapNotNull { it.deviceModel }),
            screenSizes = sortedDistinct(samples.mapNotNull { it.screenSizeLabel() }),
            captureIntervalsMs = samples.map { it.captureIntervalMs }.distinct().sorted(),
            overallRawAngleDetectionRate = rate(rawAngleDetectedCount, totalSampleCount),
            overallOrientationResolutionRate = rate(orientationResolvedCount, rawAngleDetectedCount),
            overallValidObservationRate = rate(validObservationCount, totalSampleCount),
            p50SceneStdDeg = p50SceneStdDeg,
            p95SceneStdDeg = p95SceneStdDeg,
            p50SceneP95DeviationDeg = p50SceneP95DeviationDeg,
            p95SceneP95DeviationDeg = p95SceneP95DeviationDeg,
            maximumFrameJumpDeg = maximumFrameJumpDeg,
            failureCounts = failureCounts,
            bucketReports = buildBucketReports(sceneReports),
            sceneReports = sceneReports,
            gateA = unevaluatedGate,
        )

        return report.copy(gateA = AngleObserverGateA.evaluate(report))
    }

    fun analyzeScene(samples: List<AngleObserverBenchmarkSample>): AngleObserverSceneReport {
        require(samples.isNotEmpty()) { "samples must not be empty" }

        val sceneId = samples.first().sceneId
        require(samples.all { it.sceneId == sceneId }) { "samples must share one sceneId" }

        val sortedSamples = samples.sortedWith(
            compareBy<AngleObserverBenchmarkSample> { it.sampleIndex }
                .thenBy { it.observation.timestampMs }
                .thenBy { it.observation.frameId },
        )
        val angleBucket = resolveAngleBucket(sortedSamples)
        val rawAngleDetectedCount = sortedSamples.count { it.observation.rawAngleDeg != null }
        val orientationResolvedCount = sortedSamples.count {
            it.observation.rawAngleDeg != null && it.observation.orientationResolved
        }
        val validSamples = sortedSamples.filter { it.observation.status == GuideAngleStatus.VALID }
        val validAngles = validSamples.mapNotNull { it.observation.resolvedAngleDeg }
        val circularMedianAngleDeg = validAngles.takeIf { it.isNotEmpty() }?.let(CircularAngleStatistics::medianDeg)
        val angleStdDeg = validAngles.takeIf { it.isNotEmpty() }?.let(CircularAngleStatistics::standardDeviationDeg)
        val p95DeviationDeg = validAngles.takeIf { it.isNotEmpty() }
            ?.let(CircularAngleStatistics::percentile95AbsoluteDeviationDeg)
        val maxConsecutiveJumpDeg = validAngles.takeIf { it.isNotEmpty() }
            ?.let(CircularAngleStatistics::maxConsecutiveJumpDeg)
        val medianGuideLengthPx = validSamples
            .mapNotNull { it.observation.guideLengthPx }
            .takeIf { it.isNotEmpty() }
            ?.let(CircularAngleStatistics::medianValue)
        val medianEstimatedResolutionDeg = validSamples
            .mapNotNull { it.observation.estimatedAngleResolutionDeg }
            .takeIf { it.isNotEmpty() }
            ?.let(CircularAngleStatistics::medianValue)

        return AngleObserverSceneReport(
            sceneId = sceneId,
            angleBucket = angleBucket,
            totalSampleCount = sortedSamples.size,
            rawAngleDetectedCount = rawAngleDetectedCount,
            orientationResolvedCount = orientationResolvedCount,
            validObservationCount = validSamples.size,
            rawAngleDetectionRate = rate(rawAngleDetectedCount, sortedSamples.size),
            orientationResolutionRate = rate(orientationResolvedCount, rawAngleDetectedCount),
            validObservationRate = rate(validSamples.size, sortedSamples.size),
            circularMedianAngleDeg = circularMedianAngleDeg,
            angleStdDeg = angleStdDeg,
            p95DeviationDeg = p95DeviationDeg,
            maxConsecutiveJumpDeg = maxConsecutiveJumpDeg,
            medianGuideLengthPx = medianGuideLengthPx,
            medianEstimatedResolutionDeg = medianEstimatedResolutionDeg,
            failureCounts = sortedSamples
                .filter { it.observation.status != GuideAngleStatus.VALID }
                .groupingBy { it.observation.status }
                .eachCount()
                .toSortedMap(compareBy { it.name }),
        )
    }

    private fun buildBucketReports(
        sceneReports: List<AngleObserverSceneReport>,
    ): Map<String, AngleObserverBucketReport> = sceneReports
        .filter { it.angleBucket != null }
        .groupBy { it.angleBucket ?: error("angleBucket must not be null") }
        .toSortedMap()
        .mapValues { (angleBucket, bucketSceneReports) ->
            val totalSampleCount = bucketSceneReports.sumOf { it.totalSampleCount }
            val rawAngleDetectedCount = bucketSceneReports.sumOf { it.rawAngleDetectedCount }
            val orientationResolvedCount = bucketSceneReports.sumOf { it.orientationResolvedCount }
            val validObservationCount = bucketSceneReports.sumOf { it.validObservationCount }

            AngleObserverBucketReport(
                angleBucket = angleBucket,
                sceneCount = bucketSceneReports.size,
                totalSampleCount = totalSampleCount,
                overallRawAngleDetectionRate = rate(rawAngleDetectedCount, totalSampleCount),
                overallOrientationResolutionRate = rate(orientationResolvedCount, rawAngleDetectedCount),
                overallValidObservationRate = rate(validObservationCount, totalSampleCount),
                p50SceneStdDeg = percentileOrNull(
                    values = bucketSceneReports.mapNotNull { it.angleStdDeg },
                    percentile = 0.50,
                ),
                p95SceneStdDeg = percentileOrNull(
                    values = bucketSceneReports.mapNotNull { it.angleStdDeg },
                    percentile = 0.95,
                ),
                p50SceneP95DeviationDeg = percentileOrNull(
                    values = bucketSceneReports.mapNotNull { it.p95DeviationDeg },
                    percentile = 0.50,
                ),
                p95SceneP95DeviationDeg = percentileOrNull(
                    values = bucketSceneReports.mapNotNull { it.p95DeviationDeg },
                    percentile = 0.95,
                ),
                maximumFrameJumpDeg = bucketSceneReports.mapNotNull { it.maxConsecutiveJumpDeg }.maxOrNull(),
                failureCounts = mergeFailureCounts(bucketSceneReports),
            )
        }

    private fun mergeFailureCounts(
        sceneReports: List<AngleObserverSceneReport>,
    ): Map<GuideAngleStatus, Int> = sceneReports
        .flatMap { sceneReport ->
            sceneReport.failureCounts.map { (status, count) -> status to count }
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, counts) -> counts.sum() }
        .toSortedMap(compareBy { it.name })

    private fun percentileOrNull(
        values: List<Double>,
        percentile: Double,
    ): Double? = values.takeIf { it.isNotEmpty() }?.let {
        CircularAngleStatistics.nearestRankPercentile(
            values = it,
            percentile = percentile,
        )
    }

    private fun rate(
        numerator: Int,
        denominator: Int,
    ): Double = if (denominator <= 0) 0.0 else numerator.toDouble() / denominator.toDouble()

    private fun resolveAngleBucket(samples: List<AngleObserverBenchmarkSample>): String? {
        val buckets = samples.mapNotNull { it.angleBucket }.distinct()
        return when (buckets.size) {
            0 -> null
            1 -> buckets.single()
            else -> "mixed"
        }
    }

    private fun sortedDistinct(values: List<String>): List<String> = values.distinct().sorted()

    private fun AngleObserverBenchmarkSample.screenSizeLabel(): String? {
        val widthPx = screenWidthPx ?: return null
        val heightPx = screenHeightPx ?: return null
        return "${widthPx}x${heightPx}"
    }
}
