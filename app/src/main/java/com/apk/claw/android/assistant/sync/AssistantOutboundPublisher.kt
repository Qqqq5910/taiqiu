package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.ChannelManager

internal object AssistantOutboundPublisher {
    fun publish(envelope: AssistantOutboundEnvelope) {
        when (envelope) {
            is AssistantOutboundEnvelope.Message -> {
                ChannelManager.sendMessage(envelope.channel, envelope.content, envelope.taskId)
            }

            is AssistantOutboundEnvelope.Completion -> {
                ChannelManager.onTaskComplete(
                    channel = envelope.channel,
                    taskId = envelope.taskId,
                    taskStatus = envelope.status,
                    finalReply = envelope.finalReply,
                    callTrace = envelope.callTrace,
                    totalTokens = envelope.totalTokens,
                )
            }

            is AssistantOutboundEnvelope.Image -> {
                ChannelManager.sendImage(envelope.channel, envelope.imageBytes, envelope.taskId)
            }
        }
    }
}
