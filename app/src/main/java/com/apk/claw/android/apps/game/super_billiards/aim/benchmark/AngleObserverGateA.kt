package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

data class AngleObserverGateAResult(
    val passed: Boolean,
    val failedConditions: List<String>,
    val overallValidObservationRate: Double,
    val overallOrientationResolutionRate: Double,
    val p95SceneStdDeg: Double?,
    val p95SceneDeviationDeg: Double?,
    val maximumFrameJumpDeg: Double?,
    val insufficientSceneIds: List<String>,
) {
    companion object {
        fun notEvaluated(
            overallValidObservationRate: Double,
            overallOrientationResolutionRate: Double,
            p95SceneStdDeg: Double?,
            p95SceneDeviationDeg: Double?,
            maximumFrameJumpDeg: Double?,
            insufficientSceneIds: List<String>,
        ): AngleObserverGateAResult = AngleObserverGateAResult(
            passed = false,
            failedConditions = listOf("not_evaluated"),
            overallValidObservationRate = overallValidObservationRate,
            overallOrientationResolutionRate = overallOrientationResolutionRate,
            p95SceneStdDeg = p95SceneStdDeg,
            p95SceneDeviationDeg = p95SceneDeviationDeg,
            maximumFrameJumpDeg = maximumFrameJumpDeg,
            insufficientSceneIds = insufficientSceneIds,
        )
    }
}

object AngleObserverGateA {
    const val MIN_OVERALL_VALID_OBSERVATION_RATE = 0.95
    const val MIN_OVERALL_ORIENTATION_RESOLUTION_RATE = 0.98
    const val MAX_P95_SCENE_STD_DEG = 0.5
    const val MAX_P95_SCENE_DEVIATION_DEG = 0.8
    const val MAX_FRAME_JUMP_DEG = 1.2
    const val MIN_VALID_OBSERVATIONS_PER_SCENE = 15

    fun evaluate(report: AngleObserverBenchmarkReport): AngleObserverGateAResult {
        val insufficientSceneIds = report.sceneReports
            .filter { it.validObservationCount < MIN_VALID_OBSERVATIONS_PER_SCENE }
            .map { it.sceneId }
        val failedConditions = buildList {
            if (report.overallValidObservationRate < MIN_OVERALL_VALID_OBSERVATION_RATE) {
                add("overall_valid_observation_rate_below_0.95")
            }
            if (report.overallOrientationResolutionRate < MIN_OVERALL_ORIENTATION_RESOLUTION_RATE) {
                add("overall_orientation_resolution_rate_below_0.98")
            }
            if (report.p95SceneStdDeg == null || report.p95SceneStdDeg > MAX_P95_SCENE_STD_DEG) {
                add("p95_scene_std_deg_missing_or_above_0.5")
            }
            if (report.p95SceneP95DeviationDeg == null ||
                report.p95SceneP95DeviationDeg > MAX_P95_SCENE_DEVIATION_DEG
            ) {
                add("p95_scene_p95_deviation_deg_missing_or_above_0.8")
            }
            if (report.maximumFrameJumpDeg == null || report.maximumFrameJumpDeg > MAX_FRAME_JUMP_DEG) {
                add("maximum_frame_jump_deg_missing_or_above_1.2")
            }
            if (insufficientSceneIds.isNotEmpty()) {
                add("scene_valid_observation_count_below_15")
            }
        }

        return AngleObserverGateAResult(
            passed = failedConditions.isEmpty(),
            failedConditions = failedConditions,
            overallValidObservationRate = report.overallValidObservationRate,
            overallOrientationResolutionRate = report.overallOrientationResolutionRate,
            p95SceneStdDeg = report.p95SceneStdDeg,
            p95SceneDeviationDeg = report.p95SceneP95DeviationDeg,
            maximumFrameJumpDeg = report.maximumFrameJumpDeg,
            insufficientSceneIds = insufficientSceneIds,
        )
    }
}
