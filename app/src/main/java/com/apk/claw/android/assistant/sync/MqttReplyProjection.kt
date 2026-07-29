package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel

internal object MqttReplyProjection {

    fun fromTaskRejected(
        channel: Channel,
        event: AssistantDomainEvent.TaskRejected,
    ): AssistantOutboundEnvelope.Message {
        return AssistantOutboundEnvelope.Message(
            channel = channel,
            taskId = event.taskId,
            content = event.reason,
        )
    }

    fun fromExecutionEvent(
        event: AssistantExecutionEvent,
        state: AssistantSyncState,
    ): List<AssistantOutboundEnvelope> {
        val channel = state.activeChannel ?: return emptyList()
        val activeTaskId = state.activeTaskId ?: return emptyList()
        return when (event) {
            is AssistantExecutionEvent.TaskStartRejected -> {
                if (event.taskId != activeTaskId || event.reason.isBlank()) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Message(
                            channel = channel,
                            taskId = event.taskId,
                            content = event.reason,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskThinking -> {
                if (event.taskId != activeTaskId || event.text.isBlank()) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Message(
                            channel = channel,
                            taskId = event.taskId,
                            content = event.text,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskImageReady -> {
                if (event.taskId != activeTaskId) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Image(
                            channel = channel,
                            taskId = event.taskId,
                            imageBytes = event.imageBytes,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskCompleted -> {
                if (event.taskId != activeTaskId) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Completion(
                            channel = channel,
                            taskId = event.taskId,
                            status = event.status,
                            finalReply = event.finalReply,
                            callTrace = event.callTrace,
                            totalTokens = event.totalTokens,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskFailed -> {
                if (event.taskId != activeTaskId) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Message(
                            channel = channel,
                            taskId = event.taskId,
                            content = event.error,
                        ),
                        AssistantOutboundEnvelope.Completion(
                            channel = channel,
                            taskId = event.taskId,
                            status = "ERROR",
                            finalReply = event.error,
                            callTrace = event.callTrace,
                            totalTokens = event.totalTokens,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskCancelled -> {
                if (event.taskId != activeTaskId) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Completion(
                            channel = channel,
                            taskId = event.taskId,
                            status = "CANCELLED",
                            finalReply = event.finalReply,
                            callTrace = event.callTrace,
                            totalTokens = event.totalTokens,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskToolFinished -> {
                if (event.taskId != activeTaskId || event.message.isNullOrBlank()) emptyList() else {
                    listOf(
                        AssistantOutboundEnvelope.Message(
                            channel = channel,
                            taskId = event.taskId,
                            content = event.message,
                        ),
                    )
                }
            }

            is AssistantExecutionEvent.TaskLoopUpdated,
            is AssistantExecutionEvent.TaskStarted -> emptyList()
        }
    }
}
