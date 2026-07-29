package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import com.apk.claw.android.log.LangfuseEventEnvelope
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MqttReplyProjectionTest {

    @Test
    fun taskRejected_mapsToBusyMessageEnvelope() {
        val envelope = MqttReplyProjection.fromTaskRejected(
            channel = Channel.MQTT,
            event = AssistantDomainEvent.TaskRejected(
                taskId = "task-2",
                reason = "有任务执行中，请稍候",
            ),
        )

        assertEquals(
            AssistantOutboundEnvelope.Message(
                channel = Channel.MQTT,
                taskId = "task-2",
                content = "有任务执行中，请稍候",
            ),
            envelope,
        )
    }

    @Test
    fun image_ready_event_mapsToImageEnvelope() {
        val state = AssistantSyncState.initial().copy(
            executionState = AssistantExecutionState.RUNNING,
            activeTaskId = "task-1",
            activeChannel = Channel.MQTT,
        )
        val imageBytes = byteArrayOf(1, 2, 3)

        val envelopes = MqttReplyProjection.fromExecutionEvent(
            event = AssistantExecutionEvent.TaskImageReady(
                taskId = "task-1",
                imageBytes = imageBytes,
            ),
            state = state,
        )

        val envelope = envelopes.single() as AssistantOutboundEnvelope.Image
        assertEquals(Channel.MQTT, envelope.channel)
        assertEquals("task-1", envelope.taskId)
        assertArrayEquals(imageBytes, envelope.imageBytes)
    }

    @Test
    fun completed_event_mapsToCompletionEnvelope() {
        val state = AssistantSyncState.initial().copy(
            executionState = AssistantExecutionState.RUNNING,
            activeTaskId = "task-1",
            activeChannel = Channel.MQTT,
        )
        val trace = listOf(
            LangfuseEventEnvelope(
                id = "trace-1",
                timestamp = "2026-06-25T06:00:00Z",
                type = "trace-create",
                body = mapOf("task" to "task-1"),
            ),
        )

        val envelopes = MqttReplyProjection.fromExecutionEvent(
            event = AssistantExecutionEvent.TaskCompleted(
                taskId = "task-1",
                finalReply = "任务完成",
                status = "COMPLETE",
                callTrace = trace,
                totalTokens = 12,
            ),
            state = state,
        )

        assertEquals(
            listOf(
                AssistantOutboundEnvelope.Completion(
                    channel = Channel.MQTT,
                    taskId = "task-1",
                    status = "COMPLETE",
                    finalReply = "任务完成",
                    callTrace = trace,
                    totalTokens = 12,
                ),
            ),
            envelopes,
        )
    }
}
