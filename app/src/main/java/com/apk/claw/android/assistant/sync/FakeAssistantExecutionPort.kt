package com.apk.claw.android.assistant.sync

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class FakeAssistantExecutionPort : AssistantExecutionPort {

    private val _events = MutableSharedFlow<AssistantExecutionEvent>(extraBufferCapacity = 16)

    override val events: SharedFlow<AssistantExecutionEvent> = _events.asSharedFlow()

    override fun dispatch(command: AssistantExecutionCommand) {
        when (command) {
            is AssistantExecutionCommand.StartTask -> emitStartSequence(command)
            is AssistantExecutionCommand.CancelTask -> emitCancelled(command.taskId)
            is AssistantExecutionCommand.RetryTask -> emitStartSequence(
                AssistantExecutionCommand.StartTask(
                    taskId = command.taskId,
                    query = "retry:${command.taskId}",
                    metadata = emptyMap(),
                ),
            )
        }
    }

    private fun emitStartSequence(command: AssistantExecutionCommand.StartTask) {
        emitOrFail(AssistantExecutionEvent.TaskStarted(taskId = command.taskId))
        emitOrFail(AssistantExecutionEvent.TaskLoopUpdated(taskId = command.taskId, round = 1))
        emitOrFail(
            AssistantExecutionEvent.TaskCompleted(
                taskId = command.taskId,
                finalReply = "fake-complete: ${command.query}",
                status = "COMPLETE",
            ),
        )
    }

    private fun emitCancelled(taskId: String) {
        emitOrFail(
            AssistantExecutionEvent.TaskCancelled(
                taskId = taskId,
                finalReply = "任务已取消",
            ),
        )
    }

    private fun emitOrFail(event: AssistantExecutionEvent) {
        check(_events.tryEmit(event)) {
            "Failed to emit fake execution event: $event"
        }
    }
}
