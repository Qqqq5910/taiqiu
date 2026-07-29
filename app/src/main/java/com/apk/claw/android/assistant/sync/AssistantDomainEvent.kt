package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel

internal sealed interface AssistantDomainEvent {
    data class MqttTaskReceived(
        val taskId: String,
        val channel: Channel,
        val query: String,
        val metadata: Map<String, String>,
    ) : AssistantDomainEvent

    data class MqttCancelRequested(
        val taskId: String,
    ) : AssistantDomainEvent

    data class TaskAccepted(
        val taskId: String,
    ) : AssistantDomainEvent

    data class TaskRejected(
        val taskId: String,
        val reason: String,
    ) : AssistantDomainEvent

    data class TaskStarted(
        val taskId: String,
        val channel: Channel,
    ) : AssistantDomainEvent

    data class TaskStartRejected(
        val taskId: String,
        val reason: String,
    ) : AssistantDomainEvent

    data class TaskLoopUpdated(
        val taskId: String,
        val round: Int,
    ) : AssistantDomainEvent

    data class TaskThinking(
        val taskId: String,
        val text: String,
    ) : AssistantDomainEvent

    data class TaskToolFinished(
        val taskId: String,
        val toolName: String,
        val success: Boolean,
    ) : AssistantDomainEvent

    data class TaskCompleted(
        val taskId: String,
        val finalReply: String,
        val status: String,
    ) : AssistantDomainEvent

    data class TaskFailed(
        val taskId: String,
        val error: String,
    ) : AssistantDomainEvent

    data class TaskCancelled(
        val taskId: String,
    ) : AssistantDomainEvent

    data object UiBubbleClicked : AssistantDomainEvent
    data object UiPanelDismissed : AssistantDomainEvent

    data class UiPrimaryActionClicked(
        val actionId: String,
    ) : AssistantDomainEvent
}
