package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel

internal enum class AssistantExecutionState {
    IDLE,
    PENDING,
    RUNNING,
    CANCELLING,
    SUCCESS,
    ERROR,
}

internal enum class AssistantBadgeStatus {
    IDLE,
    RUNNING,
    SUCCESS,
    ERROR,
    MESSAGE,
    PERMISSION,
}

internal enum class AssistantPanelType {
    MESSAGE,
    RUNNING,
    SUCCESS,
    ERROR,
    CUSTOM,
}

internal sealed interface AssistantDisplayState {
    data object Hidden : AssistantDisplayState
    data object BubbleOnly : AssistantDisplayState
    data class PanelExpanded(
        val panelType: AssistantPanelType,
    ) : AssistantDisplayState
}

internal data class AssistantSyncState(
    val executionState: AssistantExecutionState,
    val displayState: AssistantDisplayState,
    val activeTaskId: String?,
    val activeChannel: Channel?,
    val lastUserQuery: String?,
    val lastProgressText: String?,
    val lastFinalReply: String?,
    val lastError: String?,
    val badgeStatus: AssistantBadgeStatus,
    val pendingPanelType: AssistantPanelType?,
    val metadata: Map<String, String>,
) {
    companion object {
        fun initial(): AssistantSyncState {
            return AssistantSyncState(
                executionState = AssistantExecutionState.IDLE,
                displayState = AssistantDisplayState.BubbleOnly,
                activeTaskId = null,
                activeChannel = null,
                lastUserQuery = null,
                lastProgressText = null,
                lastFinalReply = null,
                lastError = null,
                badgeStatus = AssistantBadgeStatus.IDLE,
                pendingPanelType = null,
                metadata = emptyMap(),
            )
        }
    }
}
