package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel

internal class AssistantTaskIngress(
    private val accessibilityChecker: () -> Boolean,
    private val noAccessibilityMessageProvider: () -> String,
    private val busyMessageProvider: () -> String,
    private val replySink: (channel: Channel, content: String, messageId: String) -> Unit,
    private val eventSink: (AssistantDomainEvent) -> Unit,
) {

    fun onTaskRequested(
        channel: Channel,
        message: String,
        messageId: String,
        extraMetadata: Map<String, String>,
    ) {
        if (!accessibilityChecker()) {
            replySink(channel, noAccessibilityMessageProvider(), messageId)
            return
        }

        eventSink(
            AssistantDomainEvent.MqttTaskReceived(
                taskId = messageId,
                channel = channel,
                query = message,
                metadata = extraMetadata + mapOf(
                    "busy_message" to busyMessageProvider(),
                    "channel" to channel.name,
                ),
            ),
        )
    }
}
