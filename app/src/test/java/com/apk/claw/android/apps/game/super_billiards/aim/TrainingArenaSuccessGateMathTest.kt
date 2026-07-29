package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainingArenaSuccessGateMathTest {
    @Test
    fun zeroBallTableWaitsForFillGameInfoInsteadOfFinishingEarly() {
        assertEquals(
            TrainingArenaSuccessGateMath.State.WAIT_FOR_FILL_GAME_INFO,
            TrainingArenaSuccessGateMath.evaluate(
                fillGameInfoDetected = false,
                reliableZeroObjectBallStreak = 2,
                hasShotAttemptInCurrentSession = true,
            ),
        )
    }

    @Test
    fun fillGameInfoAfterAShotConfirmsSuccess() {
        assertEquals(
            TrainingArenaSuccessGateMath.State.SUCCESS_CONFIRMED,
            TrainingArenaSuccessGateMath.evaluate(
                fillGameInfoDetected = true,
                reliableZeroObjectBallStreak = 0,
                hasShotAttemptInCurrentSession = true,
            ),
        )
    }

    @Test
    fun fillGameInfoBeforeAnyShotWaitsForSetupInsteadOfFinishing() {
        assertEquals(
            TrainingArenaSuccessGateMath.State.SETUP_PENDING,
            TrainingArenaSuccessGateMath.evaluate(
                fillGameInfoDetected = true,
                reliableZeroObjectBallStreak = 0,
                hasShotAttemptInCurrentSession = false,
            ),
        )
    }
}
