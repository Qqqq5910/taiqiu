package com.apk.claw.android.assistant.sync

internal sealed interface AssistantExecutionCommand {
    data class StartTask(
        val taskId: String,
        val query: String,
        val metadata: Map<String, String>,
    ) : AssistantExecutionCommand

    data class CancelTask(
        val taskId: String,
    ) : AssistantExecutionCommand

    data class RetryTask(
        val taskId: String,
    ) : AssistantExecutionCommand
}
