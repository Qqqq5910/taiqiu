package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingArenaPerceptionStateMachineTest {
    @Test
    fun normalNextTurnMovesFromMotionToPendingToStableWithoutLongWait() {
        val cueTracker = TrainingCueBallStateMath.Tracker()
        val waitTracker = TrainingArenaWaitWatchdog.Tracker()

        val moving = cueTracker.observe(1, emptyList(), 6.0, frameEligibleForConfirmation = false)
        val movingWait = waitTracker.observe(transient(moving.detectionStatus, stable = false))
        val pending = cueTracker.observe(2, listOf(candidate()), 6.0, frameEligibleForConfirmation = true)
        val pendingWait = waitTracker.observe(transient(pending.detectionStatus, stable = true))
        val stable = cueTracker.observe(3, listOf(candidate(101.0, 100.0)), 6.0, frameEligibleForConfirmation = true)
        val action = waitTracker.observe(actionSignal())

        assertEquals(0, movingWait.stableActionableWaitStreak)
        assertEquals(0, pendingWait.stableActionableWaitStreak)
        assertTrue(stable.currentFrameConfirmed)
        assertEquals(0, action.stableActionableWaitStreak)
    }

    @Test
    fun oneFrameLossNeverExecutesHistoricalCoordinate() {
        val cueTracker = stableCueTracker()
        val missing = cueTracker.observe(3, emptyList(), 6.0, true)

        assertFalse(missing.currentFrameConfirmed)
        assertEquals("stable_cue_ball_reacquire_wait", missing.detectionStatus)
    }

    @Test
    fun persistentCueLossCannotReachMaxStepsStyleLoop() {
        val waitTracker = TrainingArenaWaitWatchdog.Tracker()
        var terminalAt = 0
        for (frame in 1..115) {
            val snapshot = waitTracker.observe(
                TrainingArenaWaitWatchdog.WaitSignal(
                    waiting = true,
                    category = TrainingArenaWaitWatchdog.Category.RECOVERABLE_PERCEPTION_FAILURE,
                    reason = "cue_ball_not_stable",
                    stableActionableFrame = true,
                ),
            )
            if (snapshot.terminalFailure) {
                terminalAt = frame
                break
            }
        }

        assertEquals(9, terminalAt)
    }

    private fun stableCueTracker(): TrainingCueBallStateMath.Tracker {
        val tracker = TrainingCueBallStateMath.Tracker()
        tracker.observe(1, listOf(candidate()), 6.0, true)
        tracker.observe(2, listOf(candidate(100.5, 100.0)), 6.0, true)
        return tracker
    }

    private fun candidate(x: Double = 100.0, y: Double = 100.0) = TrainingCueBallStateMath.CandidateObservation(
        id = "cue",
        center = TrainingCueBallStateMath.Point(x, y),
        areaPx = 92,
        boxWidthPx = 12.0,
        boxHeightPx = 11.0,
        estimatedRadiusPx = 6.0,
        aspectRatio = 1.09,
        fillRatio = 0.69,
        circularity = 0.46,
        effectiveAreaPx = 92,
        effectiveBoxWidthPx = 12.0,
        effectiveBoxHeightPx = 11.0,
        effectiveAspectRatio = 1.09,
        effectiveFillRatio = 0.69,
        effectiveCircularity = 0.46,
        insideTable = true,
        distanceToLastStableCueBallPx = 0.0,
        distanceToGuideOriginPx = 0.0,
        distanceToCueStickAxisPx = 0.0,
        distanceToPredictionLineOriginPx = 0.0,
        touchesGuideLine = true,
        touchesCueStick = true,
        touchesTableEdge = false,
        source = "test",
    )

    private fun transient(reason: String, stable: Boolean) = TrainingArenaWaitWatchdog.WaitSignal(
        waiting = true,
        category = TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT,
        reason = reason,
        stableActionableFrame = stable,
        stableActionableLimitEligible = false,
        countsTowardRecoveryBudget = false,
    )

    private fun actionSignal() = TrainingArenaWaitWatchdog.WaitSignal(
        waiting = false,
        category = TrainingArenaWaitWatchdog.Category.TRANSIENT_WAIT,
        reason = "candidate_generation",
        stableActionableFrame = true,
    )
}
