package com.apk.claw.android.assistant.sync

import com.apk.claw.android.TaskOrchestrator
import com.apk.claw.android.channel.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class TaskOrchestratorExecutionPort(
    private val taskOrchestrator: TaskOrchestrator,
    private val onCancelDispatched: () -> Unit = {},
) : AssistantExecutionPort {

    private val _events = MutableSharedFlow<AssistantExecutionEvent>(extraBufferCapacity = 32)

    override val events: SharedFlow<AssistantExecutionEvent> = _events.asSharedFlow()

    fun emit(event: AssistantExecutionEvent) {
        _events.tryEmit(event)
    }

    override fun dispatch(command: AssistantExecutionCommand) {
        when (command) {
            is AssistantExecutionCommand.StartTask -> dispatchStart(command)
            is AssistantExecutionCommand.CancelTask -> {
                onCancelDispatched()
                taskOrchestrator.cancelCurrentTask()
            }
            is AssistantExecutionCommand.RetryTask -> dispatchStart(
                AssistantExecutionCommand.StartTask(
                    taskId = command.taskId,
                    query = "retry:${command.taskId}",
                    metadata = emptyMap(),
                ),
            )
        }
    }

    private fun dispatchStart(command: AssistantExecutionCommand.StartTask) {
        val channel = command.metadata["channel"]
            ?.let { runCatching { Channel.valueOf(it) }.getOrNull() }
            ?: Channel.MQTT

        val accepted = taskOrchestrator.submitTask(
            channel = channel,
            task = command.query,
            messageID = command.taskId,
            extraMetadata = command.metadata,
        )
        if (!accepted) {
            emit(
                AssistantExecutionEvent.TaskStartRejected(
                    taskId = command.taskId,
                    reason = command.metadata["busy_message"] ?: "Task rejected: busy",
                ),
            )
        }
    }
}
