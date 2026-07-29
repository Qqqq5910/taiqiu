package com.apk.claw.android.apps.game.super_billiards.aim

import com.google.gson.JsonObject

object TrainingArenaDecisionContextMath {
    fun attachRuntimeGameMode(
        decision: JsonObject,
        trainingArenaMode: Boolean,
        gameMode: String,
    ) {
        if (!trainingArenaMode) return
        decision.addProperty("gameMode", gameMode)
        decision.addProperty("game_mode", gameMode)
    }

    fun isCueBallConfirmedForTrainingAction(
        stableCueBallVisible: Boolean?,
        cueBallDetectionStatus: String?,
        fallbackCueBallVisible: Boolean?,
    ): Boolean {
        if (stableCueBallVisible == true) return true
        if (cueBallDetectionStatus?.startsWith("stable_cue_ball_confirmed") == true) return true

        if (stableCueBallVisible != null || !cueBallDetectionStatus.isNullOrBlank()) return false
        return fallbackCueBallVisible == true
    }
}
