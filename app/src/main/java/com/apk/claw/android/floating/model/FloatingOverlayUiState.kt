package com.apk.claw.android.floating.model

import androidx.annotation.DrawableRes

data class FloatingOverlayUiState(
    val overlayId: String,
    val title: String? = null,
    val message: String? = null,
    val status: FloatingOverlayStatus = FloatingOverlayStatus.INFO,
    val bubbleVisible: Boolean = true,
    val panelVisible: Boolean = false,
    val initiallyExpanded: Boolean = panelVisible,
    val bubbleBadge: FloatingOverlayBubbleBadge? = null,
    val primaryButton: FloatingOverlayButtonState? = null,
    val secondaryButton: FloatingOverlayButtonState? = null,
    val closeValue: String = "dismissed",
    val timeoutMs: Long = 300_000L,
    val autoDismissMs: Long? = null,
    val taskId: String? = null,
    val metadataJson: String? = null,
    val panelContent: FloatingOverlayPanelContent? = null,
    val preferredPanelWidthDp: Int? = null,
    val preferredPanelHeightDp: Int? = null,
    val bottomClearanceDp: Int? = null,
)

data class FloatingOverlayBubbleBadge(
    @param:DrawableRes val iconRes: Int,
    val style: FloatingOverlayBubbleBadgeStyle = FloatingOverlayBubbleBadgeStyle.PUBLISH_TASK_STATUS,
)

enum class FloatingOverlayBubbleBadgeStyle {
    PUBLISH_TASK_STATUS,
}
