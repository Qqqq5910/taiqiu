package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel

internal object AssistantStateReducer {

    fun reduce(
        state: AssistantSyncState,
        event: AssistantDomainEvent,
    ): AssistantSyncState {
        return when (event) {
            is AssistantDomainEvent.MqttTaskReceived -> onMqttTaskReceived(state, event)
            is AssistantDomainEvent.MqttCancelRequested -> onMqttCancelRequested(state, event)
            is AssistantDomainEvent.TaskAccepted -> onTaskAccepted(state, event)
            is AssistantDomainEvent.TaskRejected -> onTaskRejected(state, event)
            is AssistantDomainEvent.TaskStarted -> onTaskStarted(state, event)
            is AssistantDomainEvent.TaskStartRejected -> onTaskStartRejected(state, event)
            is AssistantDomainEvent.TaskLoopUpdated -> onTaskLoopUpdated(state, event)
            is AssistantDomainEvent.TaskThinking -> onTaskThinking(state, event)
            is AssistantDomainEvent.TaskToolFinished -> onTaskToolFinished(state, event)
            is AssistantDomainEvent.TaskCompleted -> onTaskCompleted(state, event)
            is AssistantDomainEvent.TaskFailed -> onTaskFailed(state, event)
            is AssistantDomainEvent.TaskCancelled -> onTaskCancelled(state, event)
            AssistantDomainEvent.UiBubbleClicked -> onUiBubbleClicked(state)
            AssistantDomainEvent.UiPanelDismissed -> onUiPanelDismissed(state)
            is AssistantDomainEvent.UiPrimaryActionClicked -> onUiPrimaryActionClicked(state, event)
        }
    }

    private fun onMqttTaskReceived(
        state: AssistantSyncState,
        event: AssistantDomainEvent.MqttTaskReceived,
    ): AssistantSyncState {
        if (state.executionState in setOf(AssistantExecutionState.PENDING, AssistantExecutionState.RUNNING, AssistantExecutionState.CANCELLING)) {
            return state.copy(
                lastError = event.metadata["busy_message"] ?: "Task rejected: busy",
                metadata = state.metadata + event.metadata,
            )
        }

        return state.copy(
            executionState = AssistantExecutionState.PENDING,
            displayState = AssistantDisplayState.BubbleOnly,
            activeTaskId = event.taskId,
            activeChannel = event.channel,
            lastUserQuery = event.query,
            lastProgressText = null,
            lastFinalReply = null,
            lastError = null,
            badgeStatus = AssistantBadgeStatus.RUNNING,
            pendingPanelType = AssistantPanelType.MESSAGE,
            metadata = event.metadata,
        )
    }

    private fun onMqttCancelRequested(
        state: AssistantSyncState,
        event: AssistantDomainEvent.MqttCancelRequested,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.CANCELLING,
            lastProgressText = "Cancelling",
        )
    }

    private fun onTaskAccepted(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskAccepted,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.PENDING,
        )
    }

    private fun onTaskRejected(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskRejected,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.IDLE,
            activeTaskId = null,
            activeChannel = null,
            lastProgressText = null,
            lastFinalReply = null,
            lastError = event.reason,
            badgeStatus = AssistantBadgeStatus.IDLE,
            displayState = AssistantDisplayState.BubbleOnly,
            pendingPanelType = null,
        )
    }

    private fun onTaskStarted(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskStarted,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.RUNNING,
            activeChannel = event.channel,
            badgeStatus = AssistantBadgeStatus.RUNNING,
            displayState = AssistantDisplayState.BubbleOnly,
        )
    }

    private fun onTaskStartRejected(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskStartRejected,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.IDLE,
            activeTaskId = null,
            activeChannel = null,
            lastProgressText = null,
            lastFinalReply = null,
            lastError = event.reason,
            badgeStatus = AssistantBadgeStatus.IDLE,
            displayState = AssistantDisplayState.BubbleOnly,
            pendingPanelType = null,
        )
    }

    private fun onTaskLoopUpdated(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskLoopUpdated,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            lastProgressText = "Round ${event.round}",
            badgeStatus = AssistantBadgeStatus.RUNNING,
        )
    }

    private fun onTaskThinking(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskThinking,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            lastProgressText = event.text,
            badgeStatus = AssistantBadgeStatus.MESSAGE,
        )
    }

    private fun onTaskToolFinished(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskToolFinished,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            lastProgressText = if (event.success) {
                "${event.toolName} success"
            } else {
                "${event.toolName} failed"
            },
        )
    }

    private fun onTaskCompleted(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskCompleted,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        val panelType = resolvePanelType(event.status)
        return state.copy(
            executionState = if (panelType == AssistantPanelType.ERROR) AssistantExecutionState.ERROR else AssistantExecutionState.SUCCESS,
            lastProgressText = event.finalReply,
            lastFinalReply = event.finalReply,
            lastError = null,
            badgeStatus = if (panelType == AssistantPanelType.ERROR) AssistantBadgeStatus.ERROR else AssistantBadgeStatus.SUCCESS,
            displayState = AssistantDisplayState.PanelExpanded(panelType),
            pendingPanelType = panelType,
        )
    }

    private fun onTaskFailed(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskFailed,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return state.copy(
            executionState = AssistantExecutionState.ERROR,
            lastError = event.error,
            badgeStatus = AssistantBadgeStatus.ERROR,
            displayState = AssistantDisplayState.PanelExpanded(AssistantPanelType.ERROR),
            pendingPanelType = AssistantPanelType.ERROR,
        )
    }

    private fun onTaskCancelled(
        state: AssistantSyncState,
        event: AssistantDomainEvent.TaskCancelled,
    ): AssistantSyncState {
        if (state.activeTaskId != event.taskId) return state
        return AssistantSyncState.initial().copy(
            displayState = AssistantDisplayState.BubbleOnly,
            badgeStatus = AssistantBadgeStatus.IDLE,
        )
    }

    private fun onUiBubbleClicked(state: AssistantSyncState): AssistantSyncState {
        return when (state.displayState) {
            AssistantDisplayState.Hidden,
            AssistantDisplayState.BubbleOnly -> {
                val panelType = when (state.executionState) {
                    AssistantExecutionState.RUNNING,
                    AssistantExecutionState.PENDING,
                    AssistantExecutionState.CANCELLING -> state.pendingPanelType ?: AssistantPanelType.RUNNING
                    AssistantExecutionState.SUCCESS -> AssistantPanelType.SUCCESS
                    AssistantExecutionState.ERROR -> AssistantPanelType.ERROR
                    AssistantExecutionState.IDLE -> state.pendingPanelType ?: AssistantPanelType.MESSAGE
                }
                state.copy(displayState = AssistantDisplayState.PanelExpanded(panelType))
            }

            is AssistantDisplayState.PanelExpanded -> state.copy(displayState = AssistantDisplayState.BubbleOnly)
        }
    }

    private fun onUiPanelDismissed(state: AssistantSyncState): AssistantSyncState {
        return state.copy(displayState = AssistantDisplayState.BubbleOnly)
    }

    private fun onUiPrimaryActionClicked(
        state: AssistantSyncState,
        event: AssistantDomainEvent.UiPrimaryActionClicked,
    ): AssistantSyncState {
        return when (event.actionId) {
            "collapse" -> state.copy(displayState = AssistantDisplayState.BubbleOnly)
            else -> state
        }
    }

    private fun resolvePanelType(status: String): AssistantPanelType {
        return when (status.uppercase()) {
            "COMPLETE", "FINISH", "SUCCESS" -> AssistantPanelType.SUCCESS
            "CANCELLED" -> AssistantPanelType.MESSAGE
            else -> AssistantPanelType.ERROR
        }
    }
}
