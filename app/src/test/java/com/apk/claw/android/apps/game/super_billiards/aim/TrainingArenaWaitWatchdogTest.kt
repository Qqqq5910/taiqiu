package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingArenaWaitWatchdogTest {
    @Test
    fun stableActionableWaitResetsAtThirdFrame() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        val signal = recoverableSignal()

        assertFalse(tracker.observe(signal).perceptionStateReset)
        assertFalse(tracker.observe(signal).perceptionStateReset)
        val third = tracker.observe(signal)

        assertTrue(third.perceptionStateReset)
        assertEquals(3, third.stableActionableWaitStreak)
        assertEquals(1, third.perceptionRecoveryAttempt)
        assertFalse(third.terminalFailure)
    }

    @Test
    fun historicalOneHundredFifteenFrameFailureTerminatesByNinthFrame() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        var terminalAt: Int? = null
        var maxStableWait = 0
        repeat(115) { index ->
            val snapshot = tracker.observe(recoverableSignal())
            maxStableWait = maxOf(maxStableWait, snapshot.maxStableActionableWaitStreak)
            if (snapshot.terminalFailure && terminalAt == null) terminalAt = index + 1
        }

        assertEquals(9, terminalAt)
        assertEquals(3, maxStableWait)
    }

    @Test
    fun movingBallTransientWaitDoesNotConsumeRecoveryBudget() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        repeat(20) {
            val snapshot = tracker.observe(
                TrainingArenaWaitWatchdog.WaitSignal(
                    waiting = true,
                    category = TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT,
                    reason = "balls_moving",
                    stableActionableFrame = false,
                    countsTowardRecoveryBudget = false,
                ),
            )
            assertFalse(snapshot.perceptionStateReset)
            assertEquals(0, snapshot.perceptionRecoveryAttempt)
        }
    }

    @Test
    fun candidateReplanWaitNeverConsumesPerceptionRecoveryBudget() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        repeat(20) {
            val snapshot = tracker.observe(
                TrainingArenaWaitWatchdog.WaitSignal(
                    waiting = true,
                    category = TrainingArenaWaitWatchdog.Category.CANDIDATE_REPLAN,
                    reason = "candidate_replan_pending",
                    stableActionableFrame = true,
                ),
            )

            assertFalse(snapshot.perceptionStateReset)
            assertEquals(0, snapshot.stableActionableWaitStreak)
            assertEquals(0, snapshot.perceptionRecoveryAttempt)
            assertFalse(snapshot.terminalFailure)
        }
    }

    @Test
    fun cueConfirmationWaitNeverConsumesStableActionableLimit() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        repeat(20) {
            val snapshot = tracker.observe(
                TrainingArenaWaitWatchdog.WaitSignal(
                    waiting = true,
                    category = TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT,
                    reason = "cue_ball_pending_confirmation",
                    stableActionableFrame = true,
                    stableActionableLimitEligible = false,
                    countsTowardRecoveryBudget = false,
                ),
            )
            assertFalse(snapshot.perceptionStateReset)
            assertEquals(0, snapshot.stableActionableWaitStreak)
            assertEquals(0, snapshot.perceptionRecoveryAttempt)
        }
    }

    @Test
    fun stableTargetConfirmationWaitResetsByThirdFrame() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        val signal = TrainingArenaWaitWatchdog.WaitSignal(
            waiting = true,
            category = TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE,
            reason = "target_pending_confirmation",
            stableActionableFrame = true,
        )

        assertFalse(tracker.observe(signal).perceptionStateReset)
        assertFalse(tracker.observe(signal).perceptionStateReset)
        val third = tracker.observe(signal)

        assertTrue(third.perceptionStateReset)
        assertEquals(3, third.stableActionableWaitStreak)
        assertEquals(1, third.perceptionRecoveryAttempt)
    }

    @Test
    fun stateResetRequiredClearsImmediately() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        val snapshot = tracker.observe(
            TrainingArenaWaitWatchdog.WaitSignal(
                waiting = true,
                category = TrainingArenaWaitWatchdog.Category.STATE_RESET_REQUIRED,
                reason = "stable_cue_ball_track_lost",
                stableActionableFrame = true,
            ),
        )

        assertTrue(snapshot.perceptionStateReset)
        assertEquals(1, snapshot.perceptionRecoveryAttempt)
        assertEquals("stable_cue_ball_track_lost", snapshot.perceptionStateResetReason)
    }

    @Test
    fun successfulActionClearsRecoveryAttempt() {
        val tracker = TrainingArenaWaitWatchdog.Tracker()
        repeat(3) { tracker.observe(recoverableSignal()) }

        val action = tracker.observe(
            TrainingArenaWaitWatchdog.WaitSignal(
                waiting = false,
                category = TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT,
                reason = "shot_planned",
                stableActionableFrame = true,
            ),
        )

        assertEquals(0, action.perceptionRecoveryAttempt)
        assertEquals(0, action.stableActionableWaitStreak)
    }

    private fun recoverableSignal() = TrainingArenaWaitWatchdog.WaitSignal(
        waiting = true,
        category = TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE,
        reason = "cue_ball_not_stable",
        stableActionableFrame = true,
    )
}
