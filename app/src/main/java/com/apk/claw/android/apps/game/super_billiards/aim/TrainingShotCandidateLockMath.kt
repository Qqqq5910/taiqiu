package com.apk.claw.android.apps.game.super_billiards.aim

object TrainingShotCandidateLockMath {
    enum class Observation {
        NO_RESPONSE,
        REVERSED,
        OVERSHOT,
        PERCEPTION_UNCERTAIN,
        TARGET_MISSING,
        PATH_BLOCKED,
        GHOST_OUTSIDE_TABLE,
        EXPLICITLY_UNEXECUTABLE,
        TURN_CHANGED,
        TERMINAL_FAILURE,
    }

    enum class UnlockReason {
        TARGET_MISSING,
        PATH_BLOCKED,
        GHOST_OUTSIDE_TABLE,
        EXPLICITLY_UNEXECUTABLE,
        EXECUTION_FAILURE_BUDGET_EXHAUSTED,
        PERCEPTION_FAILURE_BUDGET_EXHAUSTED,
        TURN_CHANGED,
        TERMINAL_FAILURE,
    }

    data class State(
        val candidateId: String,
        val correctionAttempts: Int = 0,
        val executionFailureCount: Int = 0,
        val perceptionFailureCount: Int = 0,
        val initialAimCommandIssued: Boolean = false,
        val residualAimCommandIssued: Boolean = false,
    )

    data class Transition(
        val state: State,
        val remainsLocked: Boolean,
        val unlockReason: UnlockReason? = null,
        val candidateWasPhysicallyInvalid: Boolean = false,
        val candidateWasExecutionUnresponsive: Boolean = false,
        val candidateWasPerceptionUncertain: Boolean = false,
    )

    fun shouldIssueInitialAimCommand(state: State): Boolean = !state.initialAimCommandIssued

    fun shouldIssueResidualAimCommand(state: State): Boolean =
        state.initialAimCommandIssued && !state.residualAimCommandIssued

    fun recordInitialAimCommand(state: State): State =
        state.copy(initialAimCommandIssued = true)

    fun recordResidualAimCommand(state: State): State =
        state.copy(residualAimCommandIssued = true)

    fun observe(
        state: State,
        observation: Observation,
        executionFailureBudget: Int,
        perceptionFailureBudget: Int,
    ): Transition? {
        if (state.candidateId.isBlank() || executionFailureBudget <= 0 || perceptionFailureBudget <= 0) return null
        return when (observation) {
            Observation.NO_RESPONSE,
            Observation.REVERSED,
            -> {
                val nextState = state.copy(
                    correctionAttempts = state.correctionAttempts + 1,
                    executionFailureCount = state.executionFailureCount + 1,
                )
                if (nextState.executionFailureCount >= executionFailureBudget) {
                    Transition(
                        state = nextState,
                        remainsLocked = false,
                        unlockReason = UnlockReason.EXECUTION_FAILURE_BUDGET_EXHAUSTED,
                        candidateWasExecutionUnresponsive = true,
                    )
                } else {
                    Transition(
                        state = nextState,
                        remainsLocked = true,
                        candidateWasExecutionUnresponsive = true,
                    )
                }
            }

            Observation.PERCEPTION_UNCERTAIN -> {
                val nextState = state.copy(perceptionFailureCount = state.perceptionFailureCount + 1)
                if (nextState.perceptionFailureCount >= perceptionFailureBudget) {
                    Transition(
                        state = nextState,
                        remainsLocked = false,
                        unlockReason = UnlockReason.PERCEPTION_FAILURE_BUDGET_EXHAUSTED,
                        candidateWasPerceptionUncertain = true,
                    )
                } else {
                    Transition(
                        state = nextState,
                        remainsLocked = true,
                        candidateWasPerceptionUncertain = true,
                    )
                }
            }

            Observation.PATH_BLOCKED -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.PATH_BLOCKED,
                candidateWasPhysicallyInvalid = true,
            )

            Observation.GHOST_OUTSIDE_TABLE -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.GHOST_OUTSIDE_TABLE,
                candidateWasPhysicallyInvalid = true,
            )

            Observation.EXPLICITLY_UNEXECUTABLE -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.EXPLICITLY_UNEXECUTABLE,
                candidateWasPhysicallyInvalid = true,
            )

            Observation.TARGET_MISSING -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.TARGET_MISSING,
                candidateWasPhysicallyInvalid = true,
            )

            Observation.TURN_CHANGED -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.TURN_CHANGED,
            )

            Observation.TERMINAL_FAILURE -> Transition(
                state = state,
                remainsLocked = false,
                unlockReason = UnlockReason.TERMINAL_FAILURE,
            )

            Observation.OVERSHOT -> Transition(
                state = state.copy(correctionAttempts = state.correctionAttempts + 1),
                remainsLocked = true,
            )
        }
    }
}
