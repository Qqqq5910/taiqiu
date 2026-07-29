package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import com.apk.claw.android.log.LangfuseEventEnvelope

internal sealed interface AssistantOutboundEnvelope {
    val channel: Channel
    val taskId: String

    data class Message(
        override val channel: Channel,
        override val taskId: String,
        val content: String,
    ) : AssistantOutboundEnvelope

    data class Completion(
        override val channel: Channel,
        override val taskId: String,
        val status: String,
        val finalReply: String,
        val callTrace: List<LangfuseEventEnvelope>,
        val totalTokens: Int,
    ) : AssistantOutboundEnvelope

    data class Image(
        override val channel: Channel,
        override val taskId: String,
        val imageBytes: ByteArray,
    ) : AssistantOutboundEnvelope
}
