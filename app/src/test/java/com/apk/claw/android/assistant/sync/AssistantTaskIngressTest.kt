package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantTaskIngressTest {

    @Test
    fun onTaskRequested_repliesImmediately_whenAccessibilityUnavailable() {
        val replies = mutableListOf<Triple<Channel, String, String>>()
        val events = mutableListOf<AssistantDomainEvent>()
        val ingress = AssistantTaskIngress(
            accessibilityChecker = { false },
            noAccessibilityMessageProvider = { "无障碍未开启" },
            busyMessageProvider = { "有任务执行中，请稍候" },
            replySink = { channel, content, messageId ->
                replies += Triple(channel, content, messageId)
            },
            eventSink = { events += it },
        )

        ingress.onTaskRequested(
            channel = Channel.MQTT,
            message = "执行测试任务",
            messageId = "task-1",
            extraMetadata = mapOf("session_id" to "s-1"),
        )

        assertEquals(
            listOf(Triple(Channel.MQTT, "无障碍未开启", "task-1")),
            replies,
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun onTaskRequested_preservesMetadata_and_appendsBusyMessageAndChannel() {
        val events = mutableListOf<AssistantDomainEvent>()
        val ingress = AssistantTaskIngress(
            accessibilityChecker = { true },
            noAccessibilityMessageProvider = { "无障碍未开启" },
            busyMessageProvider = { "有任务执行中，请稍候" },
            replySink = { _, _, _ -> error("should not reply") },
            eventSink = { events += it },
        )

        ingress.onTaskRequested(
            channel = Channel.MQTT,
            message = "执行测试任务",
            messageId = "task-1",
            extraMetadata = mapOf(
                "session_id" to "s-1",
                "plan_id" to "p-1",
                "a2a_id" to "agent-1",
            ),
        )

        assertEquals(
            listOf(
                AssistantDomainEvent.MqttTaskReceived(
                    taskId = "task-1",
                    channel = Channel.MQTT,
                    query = "执行测试任务",
                    metadata = mapOf(
                        "session_id" to "s-1",
                        "plan_id" to "p-1",
                        "a2a_id" to "agent-1",
                        "busy_message" to "有任务执行中，请稍候",
                        "channel" to Channel.MQTT.name,
                    ),
                ),
            ),
            events,
        )
    }
}
