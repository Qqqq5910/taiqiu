package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingShotCandidateLockMathTest {
    @Test
    fun issuesInitialAimOnlyOnceThenReobservesWithoutAnotherTap() {
        val initial = TrainingShotCandidateLockMath.State(candidateId = "single-ball|left-bottom")

        assertTrue(TrainingShotCandidateLockMath.shouldIssueInitialAimCommand(initial))

        val afterInitialAim = TrainingShotCandidateLockMath.recordInitialAimCommand(initial)
        assertFalse(TrainingShotCandidateLockMath.shouldIssueInitialAimCommand(afterInitialAim))
        assertTrue(TrainingShotCandidateLockMath.shouldIssueResidualAimCommand(afterInitialAim))
    }

    @Test
    fun limitsSameCandidateToOneResidualAimCommand() {
        val afterInitialAim = TrainingShotCandidateLockMath.recordInitialAimCommand(
            TrainingShotCandidateLockMath.State(candidateId = "single-ball|left-bottom"),
        )

        val afterResidualAim = TrainingShotCandidateLockMath.recordResidualAimCommand(afterInitialAim)

        assertFalse(TrainingShotCandidateLockMath.shouldIssueInitialAimCommand(afterResidualAim))
        assertFalse(TrainingShotCandidateLockMath.shouldIssueResidualAimCommand(afterResidualAim))
    }

    @Test
    fun firstNoResponseKeepsTheSameCandidateLocked() {
        val transition = TrainingShotCandidateLockMath.observe(
            state = TrainingShotCandidateLockMath.State(candidateId = "single-ball|left-bottom"),
            observation = TrainingShotCandidateLockMath.Observation.NO_RESPONSE,
            executionFailureBudget = 2,
            perceptionFailureBudget = 2,
        )

        assertTrue(transition!!.remainsLocked)
        assertEquals("single-ball|left-bottom", transition.state.candidateId)
        assertEquals(1, transition.state.executionFailureCount)
        assertTrue(transition.candidateWasExecutionUnresponsive)
        assertEquals(null, transition.unlockReason)
    }

    @Test
    fun executionBudgetAllowsUnlockWithoutClaimingPhysicalInvalidity() {
        val transition = TrainingShotCandidateLockMath.observe(
            state = TrainingShotCandidateLockMath.State(
                candidateId = "single-ball|left-bottom",
                executionFailureCount = 1,
            ),
            observation = TrainingShotCandidateLockMath.Observation.NO_RESPONSE,
            executionFailureBudget = 2,
            perceptionFailureBudget = 2,
        )

        assertFalse(transition!!.remainsLocked)
        assertEquals(
            TrainingShotCandidateLockMath.UnlockReason.EXECUTION_FAILURE_BUDGET_EXHAUSTED,
            transition.unlockReason,
        )
        assertFalse(transition.candidateWasPhysicallyInvalid)
        assertTrue(transition.candidateWasExecutionUnresponsive)
    }

    @Test
    fun perceptionUncertaintyDoesNotSwitchCandidateBeforeItsOwnBudget() {
        val firstTransition = TrainingShotCandidateLockMath.observe(
            state = TrainingShotCandidateLockMath.State(candidateId = "single-ball|left-bottom"),
            observation = TrainingShotCandidateLockMath.Observation.PERCEPTION_UNCERTAIN,
            executionFailureBudget = 2,
            perceptionFailureBudget = 2,
        )
        val secondTransition = TrainingShotCandidateLockMath.observe(
            state = firstTransition!!.state,
            observation = TrainingShotCandidateLockMath.Observation.PERCEPTION_UNCERTAIN,
            executionFailureBudget = 2,
            perceptionFailureBudget = 2,
        )

        assertTrue(firstTransition.remainsLocked)
        assertFalse(secondTransition!!.remainsLocked)
        assertEquals(
            TrainingShotCandidateLockMath.UnlockReason.PERCEPTION_FAILURE_BUDGET_EXHAUSTED,
            secondTransition.unlockReason,
        )
        assertTrue(secondTransition.candidateWasPerceptionUncertain)
    }
}
