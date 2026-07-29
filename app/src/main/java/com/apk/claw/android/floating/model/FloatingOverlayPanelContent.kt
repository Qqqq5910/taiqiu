package com.apk.claw.android.floating.model

import com.apk.claw.android.floating.publish.DouYinPublishTaskOverlayStage
import com.apk.claw.android.floating.publish.PublishTaskCardState
import com.apk.claw.android.floating.publish.PublishTaskProcessCardState

sealed interface FloatingOverlayPanelContent {

    data class PublishTask(
        val overlayId: String,
        val stage: DouYinPublishTaskOverlayStage,
        val badgeText: String,
        val title: String,
        val message: String,
        val messageEmphasis: String? = null,
        val showHeaderMeta: Boolean = true,
        val taskCard: PublishTaskCardState? = null,
        val processCard: PublishTaskProcessCardState? = null,
        val supportingText: String? = null,
        val trailingEmojiHint: String? = null,
        val trailingHintImageRes: Int? = null,
        val trailingHintImageCount: Int = 0,
        val primaryActionInitiallyVisible: Boolean = true,
        val primaryActionRevealDelayMs: Long? = null,
        val trailingEmojiInitiallyVisible: Boolean = true,
    ) : FloatingOverlayPanelContent
}
