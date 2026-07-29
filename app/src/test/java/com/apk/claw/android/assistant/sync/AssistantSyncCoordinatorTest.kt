package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import com.apk.claw.android.log.LangfuseEventEnvelope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantSyncCoordinatorTest {

    @Test
    fun mqttTaskReceived_dispatchesStartTask_and_advancesThrough_executionEvents() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = mapOf("session_id" to "s-1"),
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantExecutionCommand.StartTask(
                    taskId = "task-1",
                    query = "执行测试任务",
                    metadata = mapOf("session_id" to "s-1"),
                ),
            ),
            port.commands,
        )
        assertEquals(AssistantExecutionState.PENDING, coordinator.state.value.executionState)
        assertEquals("task-1", coordinator.state.value.activeTaskId)

        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(AssistantExecutionEvent.TaskLoopUpdated(taskId = "task-1", round = 1))
        port.emit(
            AssistantExecutionEvent.TaskCompleted(
                taskId = "task-1",
                finalReply = "fake-complete: 执行测试任务",
                status = "COMPLETE",
            ),
        )

        runCurrent()

        assertEquals(AssistantExecutionState.SUCCESS, coordinator.state.value.executionState)
        assertEquals(AssistantBadgeStatus.SUCCESS, coordinator.state.value.badgeStatus)
        assertEquals(AssistantDisplayState.PanelExpanded(AssistantPanelType.SUCCESS), coordinator.state.value.displayState)
    }

    @Test
    fun cancelRequest_dispatchesCancelTask_and_clearsState_after_cancelled_event() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        runCurrent()

        coordinator.dispatch(AssistantDomainEvent.MqttCancelRequested(taskId = "task-1"))
        runCurrent()

        assertTrue(port.commands.contains(AssistantExecutionCommand.CancelTask(taskId = "task-1")))
        assertEquals(AssistantExecutionState.CANCELLING, coordinator.state.value.executionState)

        port.emit(AssistantExecutionEvent.TaskCancelled(taskId = "task-1"))
        runCurrent()

        assertEquals(AssistantExecutionState.IDLE, coordinator.state.value.executionState)
        assertEquals(AssistantBadgeStatus.IDLE, coordinator.state.value.badgeStatus)
        assertEquals(AssistantDisplayState.BubbleOnly, coordinator.state.value.displayState)
        assertEquals(null, coordinator.state.value.activeTaskId)
    }

    @Test
    fun busy_task_request_emits_rejected_reply_without_dispatching_second_start() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()

        backgroundScope.launch {
            coordinator.outbound.take(1).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "第一个任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        runCurrent()

        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-2",
                channel = Channel.MQTT,
                query = "第二个任务",
                metadata = mapOf("busy_message" to "有任务执行中，请稍候"),
            ),
        )
        runCurrent()

        assertEquals(
            listOf(
                AssistantExecutionCommand.StartTask(
                    taskId = "task-1",
                    query = "第一个任务",
                    metadata = emptyMap(),
                ),
            ),
            port.commands,
        )
        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Message(
                    channel = Channel.MQTT,
                    taskId = "task-2",
                    content = "有任务执行中，请稍候",
                ),
            ),
            outbound,
        )
        assertEquals("task-1", coordinator.state.value.activeTaskId)
        assertEquals(AssistantExecutionState.RUNNING, coordinator.state.value.executionState)
    }

    @Test
    fun start_rejected_event_emits_message_and_resets_state() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()

        backgroundScope.launch {
            coordinator.outbound.take(1).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(
            AssistantExecutionEvent.TaskStartRejected(
                taskId = "task-1",
                reason = "服务未就绪，请稍后重试",
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Message(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    content = "服务未就绪，请稍后重试",
                ),
            ),
            outbound,
        )
        assertEquals(AssistantExecutionState.IDLE, coordinator.state.value.executionState)
        assertEquals(null, coordinator.state.value.activeTaskId)
    }

    @Test
    fun image_ready_event_emits_outbound_image() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()
        val bytes = byteArrayOf(1, 2, 3)

        backgroundScope.launch {
            coordinator.outbound.take(1).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(
            AssistantExecutionEvent.TaskImageReady(
                taskId = "task-1",
                imageBytes = bytes,
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Image(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    imageBytes = bytes,
                ),
            ),
            outbound,
        )
    }

    @Test
    fun thinking_and_completion_events_emit_outbound_replies_for_active_channel() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()
        val trace = listOf(
            LangfuseEventEnvelope(
                id = "trace-1",
                timestamp = "2026-06-25T05:00:00Z",
                type = "trace-create",
                body = mapOf("task" to "task-1"),
            ),
        )

        backgroundScope.launch {
            coordinator.outbound.take(2).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(AssistantExecutionEvent.TaskThinking(taskId = "task-1", text = "正在分析页面"))
        port.emit(
            AssistantExecutionEvent.TaskCompleted(
                taskId = "task-1",
                finalReply = "任务完成",
                status = "COMPLETE",
                callTrace = trace,
                totalTokens = 42,
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Message(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    content = "正在分析页面",
                ),
                AssistantOutboundEnvelope.Completion(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    status = "COMPLETE",
                    finalReply = "任务完成",
                    callTrace = trace,
                    totalTokens = 42,
                ),
            ),
            outbound,
        )
    }

    @Test
    fun tool_finished_event_emits_progress_message() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()

        backgroundScope.launch {
            coordinator.outbound.take(1).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(
            AssistantExecutionEvent.TaskToolFinished(
                taskId = "task-1",
                toolName = "click",
                success = true,
                message = "执行[click]：成功",
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Message(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    content = "执行[click]：成功",
                ),
            ),
            outbound,
        )
    }

    @Test
    fun failed_event_emits_error_message_and_failure_completion() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()

        backgroundScope.launch {
            coordinator.outbound.take(2).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(
            AssistantExecutionEvent.TaskFailed(
                taskId = "task-1",
                error = "网络超时",
                totalTokens = 9,
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Message(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    content = "网络超时",
                ),
                AssistantOutboundEnvelope.Completion(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    status = "ERROR",
                    finalReply = "网络超时",
                    callTrace = emptyList(),
                    totalTokens = 9,
                ),
            ),
            outbound,
        )
    }

    @Test
    fun cancelled_event_emits_cancelled_completion() = runTest {
        val port = RecordingAssistantExecutionPort()
        val coordinator = AssistantSyncCoordinator(
            executionPort = port,
            scope = backgroundScope,
        )
        val outbound = mutableListOf<AssistantOutboundEnvelope>()
        val trace = listOf(
            LangfuseEventEnvelope(
                id = "trace-cancel-1",
                timestamp = "2026-06-25T05:10:00Z",
                type = "trace-create",
                body = mapOf("task" to "task-1"),
            ),
        )

        backgroundScope.launch {
            coordinator.outbound.take(1).toList(outbound)
        }

        runCurrent()
        coordinator.dispatch(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "执行测试任务",
                metadata = emptyMap(),
            ),
        )
        port.emit(AssistantExecutionEvent.TaskStarted(taskId = "task-1"))
        port.emit(
            AssistantExecutionEvent.TaskCancelled(
                taskId = "task-1",
                finalReply = "任务已取消",
                callTrace = trace,
                totalTokens = 7,
            ),
        )

        runCurrent()

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Completion(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    status = "CANCELLED",
                    finalReply = "任务已取消",
                    callTrace = trace,
                    totalTokens = 7,
                ),
            ),
            outbound,
        )
    }

    private class RecordingAssistantExecutionPort : AssistantExecutionPort {
        private val _events = MutableSharedFlow<AssistantExecutionEvent>(extraBufferCapacity = 16)
        override val events: SharedFlow<AssistantExecutionEvent> = _events.asSharedFlow()
        val commands = mutableListOf<AssistantExecutionCommand>()

        override fun dispatch(command: AssistantExecutionCommand) {
            commands += command
        }

        fun emit(event: AssistantExecutionEvent) {
            check(_events.tryEmit(event)) { "Failed to emit $event" }
        }
    }
}
