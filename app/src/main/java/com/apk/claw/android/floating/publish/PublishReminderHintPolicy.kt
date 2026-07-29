package com.apk.claw.android.floating.publish

data class PublishReminderHintState(
    val primaryActionInitiallyVisible: Boolean,
    val primaryActionRevealDelayMs: Long?,
    val trailingEmojiInitiallyVisible: Boolean,
    val shouldMarkHintShown: Boolean,
)

object PublishReminderHintPolicy {

    fun resolve(
        stage: DouYinPublishTaskOverlayStage,
        hasTrailingHint: Boolean,
        hasShownForTask: Boolean,
        primaryActionInitiallyVisible: Boolean,
        primaryActionRevealDelayMs: Long?,
        trailingEmojiInitiallyVisible: Boolean,
    ): PublishReminderHintState {
        if (stage != DouYinPublishTaskOverlayStage.PUBLISH_REMINDER || !hasTrailingHint) {
            return PublishReminderHintState(
                primaryActionInitiallyVisible = primaryActionInitiallyVisible,
                primaryActionRevealDelayMs = primaryActionRevealDelayMs,
                trailingEmojiInitiallyVisible = trailingEmojiInitiallyVisible,
                shouldMarkHintShown = false,
            )
        }

        if (hasShownForTask) {
            return PublishReminderHintState(
                primaryActionInitiallyVisible = true,
                primaryActionRevealDelayMs = null,
                trailingEmojiInitiallyVisible = false,
                shouldMarkHintShown = false,
            )
        }

        return PublishReminderHintState(
            primaryActionInitiallyVisible = primaryActionInitiallyVisible,
            primaryActionRevealDelayMs = primaryActionRevealDelayMs,
            trailingEmojiInitiallyVisible = trailingEmojiInitiallyVisible,
            shouldMarkHintShown = trailingEmojiInitiallyVisible,
        )
    }

    fun resolveTaskKey(
        explicitTaskId: String?,
        metadataJson: String?,
        overlayId: String,
    ): String {
        explicitTaskId?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        metadataJson?.let(::taskIdFromMetadataJson)?.let { return it }
        return overlayId
    }

    private fun taskIdFromMetadataJson(metadataJson: String): String? {
        return Regex("\"task_id\"\\s*:\\s*\"([^\"]+)\"")
            .find(metadataJson)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
}
