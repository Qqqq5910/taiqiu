package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class AssistantSyncCoordinator(
    private val executionPort: AssistantExecutionPort,
    scope: CoroutineScope,
) {

    private val _state = MutableStateFlow(AssistantSyncState.initial())
    val state: StateFlow<AssistantSyncState> = _state.asStateFlow()

    private val _outbound = MutableSharedFlow<AssistantOutboundEnvelope>(extraBufferCapacity = 32)
    val outbound: SharedFlow<AssistantOutboundEnvelope> = _outbound.asSharedFlow()

    private val collectorJob: Job = scope.launch {
        executionPort.events.collect { event ->
            emitOutboundFor(event)
            mapExecutionEvent(event)?.let(::dispatch)
        }
    }

    fun dispatch(event: AssistantDomainEvent) {
        val currentState = _state.value
        val nextState = AssistantStateReducer.reduce(currentState, event)
        _state.value = nextState

        when (event) {
            is AssistantDomainEvent.MqttTaskReceived -> {
                if (nextState.activeTaskId == event.taskId && nextState.executionState == AssistantExecutionState.PENDING) {
                    executionPort.dispatch(
                        AssistantExecutionCommand.StartTask(
                            taskId = event.taskId,
                            query = event.query,
                            metadata = event.metadata,
                        ),
                    )
                } else if (currentState.activeTaskId != null && currentState.activeTaskId != event.taskId) {
                    val busyMessage = event.metadata["busy_message"] ?: currentState.lastError ?: "Task rejected: busy"
                    val rejectedEvent = AssistantDomainEvent.TaskRejected(
                        taskId = event.taskId,
                        reason = busyMessage,
                    )
                    _outbound.tryEmit(
                        MqttReplyProjection.fromTaskRejected(
                            channel = event.channel,
                            event = rejectedEvent,
                        ),
                    )
                }
            }

            is AssistantDomainEvent.MqttCancelRequested -> {
                if (nextState.executionState == AssistantExecutionState.CANCELLING) {
                    executionPort.dispatch(AssistantExecutionCommand.CancelTask(event.taskId))
                }
            }

            else -> Unit
        }
    }

    private fun emitOutboundFor(event: AssistantExecutionEvent) {
        val envelopes = MqttReplyProjection.fromExecutionEvent(event, _state.value)
        envelopes.forEach { _outbound.tryEmit(it) }
    }

    private fun mapExecutionEvent(event: AssistantExecutionEvent): AssistantDomainEvent? {
        return when (event) {
            is AssistantExecutionEvent.TaskStarted -> AssistantDomainEvent.TaskStarted(
                taskId = event.taskId,
                channel = _state.value.activeChannel ?: Channel.MQTT,
            )

            is AssistantExecutionEvent.TaskStartRejected -> AssistantDomainEvent.TaskStartRejected(
                taskId = event.taskId,
                reason = event.reason,
            )

            is AssistantExecutionEvent.TaskLoopUpdated -> AssistantDomainEvent.TaskLoopUpdated(
                taskId = event.taskId,
                round = event.round,
            )

            is AssistantExecutionEvent.TaskThinking -> AssistantDomainEvent.TaskThinking(
                taskId = event.taskId,
                text = event.text,
            )

            is AssistantExecutionEvent.TaskToolFinished -> AssistantDomainEvent.TaskToolFinished(
                taskId = event.taskId,
                toolName = event.toolName,
                success = event.success,
            )

            is AssistantExecutionEvent.TaskImageReady -> null

            is AssistantExecutionEvent.TaskCompleted -> AssistantDomainEvent.TaskCompleted(
                taskId = event.taskId,
                finalReply = event.finalReply,
                status = event.status,
            )

            is AssistantExecutionEvent.TaskFailed -> AssistantDomainEvent.TaskFailed(
                taskId = event.taskId,
                error = event.error,
            )

            is AssistantExecutionEvent.TaskCancelled -> AssistantDomainEvent.TaskCancelled(
                taskId = event.taskId,
            )
        }
    }

    fun close() {
        collectorJob.cancel()
    }
}
