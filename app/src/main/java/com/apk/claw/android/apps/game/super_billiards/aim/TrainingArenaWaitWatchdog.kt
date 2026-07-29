package com.apk.claw.android.apps.game.super_billiards.aim

object TrainingArenaWaitWatchdog {
    const val MAX_STABLE_ACTIONABLE_WAIT_STREAK = 3
    const val MAX_PERCEPTION_RECOVERY_ATTEMPTS = 3

    enum class Category {
        TRANSIENT_WAIT,
        CANDIDATE_REPLAN,
        RECOVERABLE_PERCEPTION_FAILURE,
        STATE_RESET_REQUIRED,
        TERMINAL_FAILURE,
    }

    data class WaitSignal(
        val waiting: Boolean,
        val category: Category,
        val reason: String,
        val stableActionableFrame: Boolean,
        val stableActionableLimitEligible: Boolean = true,
        val countsTowardRecoveryBudget: Boolean = true,
    )

    data class Snapshot(
        val trainingWaitCategory: Category?,
        val trainingWaitReason: String?,
        val trainingWaitStreak: Int,
        val maxTrainingWaitStreak: Int,
        val stableActionableWaitStreak: Int,
        val maxStableActionableWaitStreak: Int,
        val perceptionRecoveryAttempt: Int,
        val perceptionRecoveryReason: String?,
        val perceptionStateReset: Boolean,
        val perceptionStateResetReason: String?,
        val terminalFailure: Boolean,
        val stoppedBy: String?,
    )

    class Tracker {
        private var currentCategory: Category? = null
        private var currentReason: String? = null
        private var waitStreak = 0
        private var maxWaitStreak = 0
        private var stableActionableWaitStreak = 0
        private var maxStableActionableWaitStreak = 0
        private var recoveryAttempt = 0
        private var recoveryReason: String? = null

        fun observe(signal: WaitSignal): Snapshot {
            if (!signal.waiting) {
                currentCategory = null
                currentReason = null
                waitStreak = 0
                stableActionableWaitStreak = 0
                recoveryAttempt = 0
                recoveryReason = null
                return snapshot()
            }

            if (currentCategory == signal.category && currentReason == signal.reason) {
                waitStreak += 1
            } else {
                currentCategory = signal.category
                currentReason = signal.reason
                waitStreak = 1
            }
            maxWaitStreak = maxOf(maxWaitStreak, waitStreak)
            val candidateReplanWait = signal.category == Category.CANDIDATE_REPLAN
            stableActionableWaitStreak = if (
                signal.stableActionableFrame &&
                    signal.stableActionableLimitEligible &&
                    !candidateReplanWait
            ) {
                stableActionableWaitStreak + 1
            } else {
                0
            }
            maxStableActionableWaitStreak = maxOf(maxStableActionableWaitStreak, stableActionableWaitStreak)

            val resetRequired = !candidateReplanWait && (
                signal.category == Category.STATE_RESET_REQUIRED ||
                    stableActionableWaitStreak >= MAX_STABLE_ACTIONABLE_WAIT_STREAK
                )
            if (!resetRequired) return snapshot()

            val resetReason = if (signal.category == Category.STATE_RESET_REQUIRED) {
                signal.reason
            } else {
                "stable_actionable_wait_limit:${signal.reason}"
            }
            val countsTowardRecoveryBudget = signal.countsTowardRecoveryBudget && !candidateReplanWait
            if (countsTowardRecoveryBudget) {
                recoveryAttempt += 1
                recoveryReason = signal.reason
            }
            val terminal = countsTowardRecoveryBudget && recoveryAttempt >= MAX_PERCEPTION_RECOVERY_ATTEMPTS
            val triggerWaitStreak = waitStreak
            val triggerStableStreak = stableActionableWaitStreak
            val triggerCategory = if (terminal) Category.TERMINAL_FAILURE else signal.category

            currentCategory = null
            currentReason = null
            waitStreak = 0
            stableActionableWaitStreak = 0

            return Snapshot(
                trainingWaitCategory = triggerCategory,
                trainingWaitReason = signal.reason,
                trainingWaitStreak = triggerWaitStreak,
                maxTrainingWaitStreak = maxWaitStreak,
                stableActionableWaitStreak = triggerStableStreak,
                maxStableActionableWaitStreak = maxStableActionableWaitStreak,
                perceptionRecoveryAttempt = recoveryAttempt,
                perceptionRecoveryReason = recoveryReason,
                perceptionStateReset = true,
                perceptionStateResetReason = resetReason,
                terminalFailure = terminal,
                stoppedBy = "training_perception_recovery_limit".takeIf { terminal },
            )
        }

        fun snapshot(): Snapshot = Snapshot(
            trainingWaitCategory = currentCategory,
            trainingWaitReason = currentReason,
            trainingWaitStreak = waitStreak,
            maxTrainingWaitStreak = maxWaitStreak,
            stableActionableWaitStreak = stableActionableWaitStreak,
            maxStableActionableWaitStreak = maxStableActionableWaitStreak,
            perceptionRecoveryAttempt = recoveryAttempt,
            perceptionRecoveryReason = recoveryReason,
            perceptionStateReset = false,
            perceptionStateResetReason = null,
            terminalFailure = false,
            stoppedBy = null,
        )

        fun resetAll() {
            currentCategory = null
            currentReason = null
            waitStreak = 0
            maxWaitStreak = 0
            stableActionableWaitStreak = 0
            maxStableActionableWaitStreak = 0
            recoveryAttempt = 0
            recoveryReason = null
        }
    }
}
