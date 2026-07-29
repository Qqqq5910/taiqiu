package com.apk.claw.android.apps.game.super_billiards.aim

object TrainingArenaSuccessGateMath {
    enum class State {
        CONTINUE_PLAYING,
        SETUP_PENDING,
        WAIT_FOR_FILL_GAME_INFO,
        SUCCESS_CONFIRMED,
    }

    fun evaluate(
        fillGameInfoDetected: Boolean,
        reliableZeroObjectBallStreak: Int,
        hasShotAttemptInCurrentSession: Boolean,
    ): State = when {
        fillGameInfoDetected && hasShotAttemptInCurrentSession -> State.SUCCESS_CONFIRMED
        fillGameInfoDetected -> State.SETUP_PENDING
        reliableZeroObjectBallStreak >= 2 -> State.WAIT_FOR_FILL_GAME_INFO
        else -> State.CONTINUE_PLAYING
    }
}
