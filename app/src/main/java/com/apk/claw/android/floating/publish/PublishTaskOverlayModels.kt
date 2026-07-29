package com.apk.claw.android.floating.publish

import androidx.annotation.DrawableRes
import com.apk.claw.android.floating.model.FloatingOverlayButtonState

enum class DouYinPublishTaskOverlayStage {
    SILENT_INTRO,
    TASK_TRIGGERED,
    DOWNLOADING_MATERIAL,
    DOWNLOAD_FAILED,
    TIKTOK_HANDOFF,
    PUBLISH_REMINDER,
    VERIFICATION_READY,
    VERIFYING,
    VERIFICATION_FAILED_RETRYABLE,
    PUBLISH_SUCCESS,
    PUBLISH_FAILED,
    PERMISSION_CHECKING,
    PERMISSION_FAILED;

    val paramName: String
        get() = name.lowercase()

    companion object {
        fun fromParam(value: String?): DouYinPublishTaskOverlayStage? {
            val normalized = value?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
            return entries.firstOrNull { it.paramName == normalized }
        }
    }
}

data class PublishTaskOverlayPayload(
    val taskStatusText: String = "待发布",
    val countdownText: String? = null,
    val videoUri: String = "",
    @param:DrawableRes val videoCoverRes: Int? = null,
    val videoCoverUrl: String? = null,
    val durationText: String = PublishMediaMetadataResolver.UNKNOWN_DURATION_TEXT,
    val sizeText: String = PublishMediaMetadataResolver.UNKNOWN_SIZE_TEXT,
    val titleText: String = "",
    val descriptionText: String = "",
    val hashtagsText: String = "",
    val poiName: String = "",
    val poiAddress: String = "",
    val keepAliveDaysText: String = "X 天",
    val downloadProgress: Float? = null,
    val downloadProgressText: String? = null,
    val downloadFailed: Boolean = false,
)

enum class PublishTaskCardTone { NEUTRAL, SUCCESS, ERROR }

enum class PublishTaskProcessCardStyle {
    DEFAULT,
    TIKTOK_HANDOFF,
    VERIFYING,
}

data class PublishTaskMediaPreviewState(
    @param:DrawableRes val coverRes: Int? = null,
    val coverUrl: String? = null,
    val videoUri: String? = null,
    val durationText: String,
    val sizeText: String,
    val showPlayButton: Boolean = true,
) {
    val preferredCoverUrl: String?
        get() = coverUrl?.takeIf { it.isNotBlank() }

    val playableVideoUri: String?
        get() = videoUri
            ?.trim()
            ?.takeIf { showPlayButton && it.isNotBlank() }
}

data class PublishTaskMetadataRowState(
    @param:DrawableRes val iconRes: Int,
    val label: String,
    val value: String,
    val supportingText: String? = null,
)

data class PublishTaskCardState(
    val statusText: String,
    @param:DrawableRes val statusIconRes: Int,
    val countdownText: String? = null,
    val tone: PublishTaskCardTone = PublishTaskCardTone.NEUTRAL,
    val mediaPreview: PublishTaskMediaPreviewState,
    val titleRow: PublishTaskMetadataRowState?,
    val descriptionRow: PublishTaskMetadataRowState?,
    val hashtagsRow: PublishTaskMetadataRowState?,
    val poiRow: PublishTaskMetadataRowState?,
    val footerPrimaryAction: FloatingOverlayButtonState? = null,
    val footerSupportingText: String? = null,
    val footerSupportingTextEmphasis: String? = null,
)

data class PublishTaskProcessCardState(
    @param:DrawableRes val iconRes: Int,
    val title: String,
    val tone: PublishTaskCardTone = PublishTaskCardTone.NEUTRAL,
    val progress: Float? = null,
    val style: PublishTaskProcessCardStyle = PublishTaskProcessCardStyle.DEFAULT,
)
