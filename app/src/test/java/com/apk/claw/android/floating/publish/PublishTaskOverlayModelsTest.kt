package com.apk.claw.android.floating.publish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PublishTaskOverlayModelsTest {

    @Test
    fun stage_coversGitBackedBusinessPublishStates_withoutDeprecatedPermissionAndLegacyTiktokStages() {
        val names = DouYinPublishTaskOverlayStage.entries.map { it.name }

        assertEquals(
            listOf(
                "SILENT_INTRO",
                "TASK_TRIGGERED",
                "DOWNLOADING_MATERIAL",
                "DOWNLOAD_FAILED",
                "TIKTOK_HANDOFF",
                "PUBLISH_REMINDER",
                "VERIFICATION_READY",
                "VERIFYING",
                "VERIFICATION_FAILED_RETRYABLE",
                "PUBLISH_SUCCESS",
                "PUBLISH_FAILED",
                "PERMISSION_CHECKING",
                "PERMISSION_FAILED",
            ),
            names,
        )
        names.forEach { assertFalse(it.contains("HAPPY", ignoreCase = true)) }
        assertFalse(names.contains("CHECKING_PERMISSION"))
        assertFalse(names.contains("PERMISSION_REQUIRED"))
        assertFalse(names.contains("PERMISSION_GRANTED"))
        assertFalse(names.contains("MATERIAL_READY"))
        assertFalse(names.contains("JUMPING_TO_TIKTOK"))
        assertFalse(names.contains("TIKTOK_READY"))
    }

    @Test
    fun stage_paramName_isStableLowercaseToolValue() {
        assertEquals("tiktok_handoff", DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF.paramName)
        assertEquals("verification_failed_retryable", DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE.paramName)
        assertEquals("publish_success", DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS.paramName)
        assertEquals(
            DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE,
            DouYinPublishTaskOverlayStage.fromParam("verification_failed_retryable"),
        )
    }

    @Test
    fun stage_fromParam_rejectsMissingUnknownDeprecatedPermissionAndLegacyTiktokHandoffValues() {
        assertNull(DouYinPublishTaskOverlayStage.fromParam(null))
        assertNull(DouYinPublishTaskOverlayStage.fromParam(""))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("checking_permission"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("permission_required"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("permission_granted"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("jumping_to_target_app"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("material_ready"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("jumping_to_tiktok"))
        assertNull(DouYinPublishTaskOverlayStage.fromParam("tiktok_ready"))
    }

    @Test
    fun mediaPreview_prefersRemoteCoverUrlBeforeLocalPlaceholder() {
        val media = PublishTaskMediaPreviewState(
            coverRes = 123,
            coverUrl = "https://example.com/cover.jpg",
            videoUri = "https://example.com/video.mp4",
            durationText = "00:36",
            sizeText = "12M",
        )

        assertEquals("https://example.com/cover.jpg", media.preferredCoverUrl)
    }

    @Test
    fun mediaPreview_exposesPlayableUriOnlyWhenPlayButtonAndUriAreAvailable() {
        assertNull(
            PublishTaskMediaPreviewState(
                videoUri = "",
                durationText = "00:36",
                sizeText = "12M",
            ).playableVideoUri,
        )
        assertNull(
            PublishTaskMediaPreviewState(
                videoUri = "   ",
                durationText = "00:36",
                sizeText = "12M",
            ).playableVideoUri,
        )
        assertNull(
            PublishTaskMediaPreviewState(
                videoUri = "https://example.com/video.mp4",
                durationText = "00:36",
                sizeText = "12M",
                showPlayButton = false,
            ).playableVideoUri,
        )
        assertEquals(
            "https://example.com/video.mp4",
            PublishTaskMediaPreviewState(
                videoUri = "  https://example.com/video.mp4  ",
                durationText = "00:36",
                sizeText = "12M",
            ).playableVideoUri,
        )
    }
}
