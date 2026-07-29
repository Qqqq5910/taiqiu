package com.apk.claw.android.apps.game.super_billiards.aim

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingArenaDecisionContextMathTest {
    @Test
    fun trainingArenaAttachesRuntimeGameModeAliases() {
        val decision = JsonObject()

        TrainingArenaDecisionContextMath.attachRuntimeGameMode(
            decision = decision,
            trainingArenaMode = true,
            gameMode = "8_ball_training_arena",
        )

        assertEquals("8_ball_training_arena", decision.get("gameMode").asString)
        assertEquals("8_ball_training_arena", decision.get("game_mode").asString)
    }

    @Test
    fun rankedDecisionIsUnchanged() {
        val decision = JsonObject()

        TrainingArenaDecisionContextMath.attachRuntimeGameMode(
            decision = decision,
            trainingArenaMode = false,
            gameMode = "8_ball_ranked",
        )

        assertFalse(decision.has("gameMode"))
        assertFalse(decision.has("game_mode"))
    }

    @Test
    fun stableCueTrackerOverridesGenericBallCountFalse() {
        assertTrue(
            TrainingArenaDecisionContextMath.isCueBallConfirmedForTrainingAction(
                stableCueBallVisible = true,
                cueBallDetectionStatus = "stable_cue_ball_confirmed_strong_anchor",
                fallbackCueBallVisible = false,
            ),
        )
    }

    @Test
    fun genericCueCountCannotBypassPendingTrainingTracker() {
        assertFalse(
            TrainingArenaDecisionContextMath.isCueBallConfirmedForTrainingAction(
                stableCueBallVisible = false,
                cueBallDetectionStatus = "cue_ball_pending_confirmation",
                fallbackCueBallVisible = true,
            ),
        )
    }

    @Test
    fun legacyDecisionMayUseGenericCueVisibility() {
        assertTrue(
            TrainingArenaDecisionContextMath.isCueBallConfirmedForTrainingAction(
                stableCueBallVisible = null,
                cueBallDetectionStatus = null,
                fallbackCueBallVisible = true,
            ),
        )
    }
}
