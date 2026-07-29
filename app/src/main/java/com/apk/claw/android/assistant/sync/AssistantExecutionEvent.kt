package com.apk.claw.android.assistant.sync

import com.apk.claw.android.log.LangfuseEventEnvelope

internal sealed interface AssistantExecutionEvent {
    data class TaskStarted(
        val taskId: String,
    ) : AssistantExecutionEvent

    data class TaskStartRejected(
        val taskId: String,
        val reason: String,
    ) : AssistantExecutionEvent

    data class TaskLoopUpdated(
        val taskId: String,
        val round: Int,
    ) : AssistantExecutionEvent

    data class TaskThinking(
        val taskId: String,
        val text: String,
    ) : AssistantExecutionEvent

    data class TaskToolFinished(
        val taskId: String,
        val toolName: String,
        val success: Boolean,
        val message: String? = null,
    ) : AssistantExecutionEvent

    data class TaskImageReady(
        val taskId: String,
        val imageBytes: ByteArray,
    ) : AssistantExecutionEvent

    data class TaskCompleted(
        val taskId: String,
        val finalReply: String,
        val status: String,
        val callTrace: List<LangfuseEventEnvelope> = emptyList(),
        val totalTokens: Int = 0,
    ) : AssistantExecutionEvent

    data class TaskFailed(
        val taskId: String,
        val error: String,
        val callTrace: List<LangfuseEventEnvelope> = emptyList(),
        val totalTokens: Int = 0,
    ) : AssistantExecutionEvent

    data class TaskCancelled(
        val taskId: String,
        val finalReply: String = "",
        val callTrace: List<LangfuseEventEnvelope> = emptyList(),
        val totalTokens: Int = 0,
    ) : AssistantExecutionEvent
}
