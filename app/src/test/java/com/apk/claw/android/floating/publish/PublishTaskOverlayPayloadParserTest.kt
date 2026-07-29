package com.apk.claw.android.floating.publish

import com.apk.claw.android.R
import com.apk.claw.android.floating.model.FloatingOverlayButtonStyle
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishTaskOverlayPayloadParserTest {

    @Test
    fun parse_mapsToolParamsIntoPublishTaskPanelContent() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "task_status_text" to "待发布",
                "dispatch_deadline" to "2099-07-02T19:50",
                "video_uri" to "https://example.com/video.mp4",
                "video_cover_url" to "https://example.com/cover.jpg",
                "duration_text" to "00:15",
                "size_text" to "8M",
                "title" to "标题",
                "description" to "正文",
                "hashtags" to "#探店 #美食",
                "poi_name" to "茶百道",
                "poi_address" to "成都",
                "keep_alive_days_text" to "7 天",
                "download_progress" to 0.3,
                "download_progress_text" to "素材打包下载中(30%)",
                "download_failed" to true,
                "confirm_value" to "start_publish",
                "timeout_ms" to 4567,
                "auto_dismiss_ms" to 1234,
                "task_id" to "task-1",
                "metadata_json" to "{\"task_id\":\"1\"}",
            ),
            overlayId = "publish_task_parser",
        )

        assertEquals("publish_task_parser", state.overlayId)
        assertEquals(4567L, state.timeoutMs)
        assertEquals(1234L, state.autoDismissMs)
        assertEquals("task-1", state.taskId)
        assertEquals("{\"task_id\":\"1\"}", state.metadataJson)
        assertTrue(state.panelContent is FloatingOverlayPanelContent.PublishTask)
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals(DouYinPublishTaskOverlayStage.TASK_TRIGGERED, content.stage)
        val taskCard = content.taskCard
        assertEquals("待发布", taskCard?.statusText)
        assertTrue(taskCard?.countdownText?.startsWith("剩余 ") == true)
        assertTrue(taskCard?.countdownText?.contains("天") == true)
        assertEquals("https://example.com/video.mp4", taskCard?.mediaPreview?.videoUri)
        assertEquals("https://example.com/video.mp4", taskCard?.mediaPreview?.playableVideoUri)
        assertEquals("https://example.com/cover.jpg", taskCard?.mediaPreview?.preferredCoverUrl)
        assertEquals(
            "media preview should use video cover placeholder as local fallback",
            R.drawable.video_cover_placeholder,
            taskCard?.mediaPreview?.coverRes,
        )
        assertEquals("00:15", taskCard?.mediaPreview?.durationText)
        assertEquals("8M", taskCard?.mediaPreview?.sizeText)
        assertEquals(R.drawable.task_detail_title, taskCard?.titleRow?.iconRes)
        assertEquals("标题", taskCard?.titleRow?.value)
        assertEquals("正文", taskCard?.descriptionRow?.value)
        assertEquals("#探店 #美食", taskCard?.hashtagsRow?.value)
        assertEquals("茶百道", taskCard?.poiRow?.value)
        assertEquals("成都", taskCard?.poiRow?.supportingText)
        assertEquals("start_publish", taskCard?.footerPrimaryAction?.value)

        val downloadState = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "stage" to "downloading_material",
                "download_progress" to 0.3,
                "download_progress_text" to "素材打包下载中(30%)",
            ),
            overlayId = "download_progress",
        )
        val downloadContent = downloadState.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals("素材打包下载中(30%)", downloadContent.processCard?.title)
        assertEquals(0.3f, downloadContent.processCard?.progress)

        val failedState = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "download_failed",
                "confirm_value" to "retry_download",
                "download_failed" to true,
            ),
            overlayId = "download_failed",
        )
        val failedContent = failedState.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals(DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED, failedContent.stage)
        assertEquals("下载失败", failedContent.processCard?.title)
        assertEquals("retry_download", failedState.primaryButton?.value)
    }

    @Test
    fun parse_omitsEmptyMetadataRowsFromTaskCard() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "publish_success",
                "title" to " ",
                "description" to "",
                "hashtags" to " ",
                "poi_name" to "",
            ),
            overlayId = "empty_metadata_rows",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        val taskCard = content.taskCard

        assertNull(taskCard?.titleRow)
        assertNull(taskCard?.descriptionRow)
        assertNull(taskCard?.hashtagsRow)
        assertNull(taskCard?.poiRow)
        assertEquals(R.drawable.video_cover_placeholder, taskCard?.mediaPreview?.coverRes)
    }

    @Test
    fun parse_keepsPoiRowWhenOnlyPoiAddressExists() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "publish_failed",
                "poi_address" to "成都市成华区双庆路万象城",
            ),
            overlayId = "poi_address_only",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("", content.taskCard?.poiRow?.value)
        assertEquals("成都市成华区双庆路万象城", content.taskCard?.poiRow?.supportingText)
    }

    @Test
    fun parse_mapsPublishReminderIntoFigmaCtaRevealContract() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "publish_reminder",
            ),
            overlayId = "publish_reminder",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("publish_reminder", content.overlayId)
        assertEquals(140, state.bottomClearanceDp)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(DouYinPublishTaskOverlayStage.PUBLISH_REMINDER, content.stage)
        assertEquals(
            "内容已填充完成。请点击抖音右下方「发作品」按钮完成发布。发布成功后，记得回来确认哦。",
            content.message,
        )
        assertEquals("确认已完成发布", state.primaryButton?.text)
        assertEquals("publish_done", state.primaryButton?.value)
        assertEquals(false, content.primaryActionInitiallyVisible)
        assertEquals(10_000L, content.primaryActionRevealDelayMs)
        assertNull(content.trailingEmojiHint)
        assertEquals(R.drawable.publish_reminder_finger, content.trailingHintImageRes)
        assertEquals(3, content.trailingHintImageCount)
        assertEquals(true, content.trailingEmojiInitiallyVisible)
    }

    @Test
    fun parse_mapsVerificationReadyIntoFigmaStartVerificationContract() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "verification_ready",
            ),
            overlayId = "verification_ready",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(DouYinPublishTaskOverlayStage.VERIFICATION_READY, content.stage)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(220, state.preferredPanelHeightDp)
        assertEquals(
            "请确认作品已发布至你的抖音主页。并在30分钟内尽快点击启动检测，超时未检测，或检测失败，任务将会判定为不达标。",
            content.message,
        )
        assertEquals("任务待检测", content.processCard?.title)
        assertEquals("启动检测", state.primaryButton?.text)
        assertEquals("start_verification", state.primaryButton?.value)
        assertNull(state.autoDismissMs)
    }

    @Test
    fun parse_defaultsVerifyingToTwoSecondAutoDismiss() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "verifying",
            ),
            overlayId = "verifying",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(DouYinPublishTaskOverlayStage.VERIFYING, content.stage)
        assertEquals(2_000L, state.autoDismissMs)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(110, state.preferredPanelHeightDp)
        assertEquals("正在打开你的抖音主页并检测作品，期间请勿操作手机。", content.message)
        assertEquals("任务检测中...", content.processCard?.title)
        assertEquals(PublishTaskProcessCardStyle.VERIFYING, content.processCard?.style)
        assertNull(state.primaryButton)
    }

    @Test
    fun parse_mapsVerificationFailedRetryableIntoFigmaRestartContract() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "verification_failed_retryable",
                "confirm_value" to "restart_verification",
                "description" to "探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒",
                "hashtags" to "#火锅探店 #本地美食 #城市服务",
                "poi_name" to "川味火锅（万象城店）",
                "poi_address" to "成都市成华区双庆路万象城",
            ),
            overlayId = "verification_failed_retryable",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE, content.stage)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(384, state.preferredPanelHeightDp)
        assertEquals("检测已超时或未通过检测，请重启检测。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals("探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒", content.taskCard?.descriptionRow?.value)
        assertEquals("#火锅探店 #本地美食 #城市服务", content.taskCard?.hashtagsRow?.value)
        assertEquals("川味火锅（万象城店）", content.taskCard?.poiRow?.value)
        assertEquals("成都市成华区双庆路万象城", content.taskCard?.poiRow?.supportingText)
        assertEquals("重启检测", state.primaryButton?.text)
        assertEquals("restart_verification", state.primaryButton?.value)
    }

    @Test
    fun parse_mapsPublishFailedIntoFinalFigmaContractWithoutRetry() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "publish_failed",
                "description" to "探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒",
            ),
            overlayId = "publish_failed",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(DouYinPublishTaskOverlayStage.PUBLISH_FAILED, content.stage)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(322, state.preferredPanelHeightDp)
        assertEquals("暂未检测到相关作品，当前任务不达标。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals("探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒", content.taskCard?.descriptionRow?.value)
        assertNull(content.processCard)
        assertNull(state.primaryButton)
    }

    @Test
    fun parse_mapsPublishSuccessKeepAliveDaysIntoFigmaCopy() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "publish_success",
                "keep_alive_days_text" to "14天",
            ),
            overlayId = "publish_success",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS, content.stage)
        assertEquals(false, content.showHeaderMeta)
        assertEquals(402, state.preferredPanelHeightDp)
        assertEquals(
            "已检测到作品。请保持该作品在线 14 天，满足要求后任务才会达标。",
            content.message,
        )
        assertEquals("请保持该作品在线 14 天", content.messageEmphasis)
        assertEquals("我知道了", state.primaryButton?.text)
        assertEquals("publish_success_acknowledged", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
    }

    @Test
    fun parse_allowsExplicitVerifyingAutoDismissOverride() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "verifying",
                "auto_dismiss_ms" to 3_500,
            ),
            overlayId = "verifying_override",
        )

        assertEquals(3_500L, state.autoDismissMs)
    }

    @Test
    fun parse_keepsBubbleVisibleWhenBubbleVisibleFalseIsPassed() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "verifying",
                "bubble_visible" to false,
            ),
            overlayId = "verifying_bubble_visible_ignored",
        )

        assertEquals(true, state.bubbleVisible)
    }
    @Test
    fun parse_calculatesCountdownFromDispatchDeadlineInShanghaiTime() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "dispatch_deadline" to "2099-07-02T19:50",
            ),
            overlayId = "dispatch_deadline_countdown",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        val countdownText = content.taskCard?.countdownText.orEmpty()

        assertTrue(countdownText.startsWith("剩余 "))
        assertTrue(countdownText.contains("天"))
        assertTrue(countdownText != "剩余 2 天 13 小时")
    }

    @Test
    fun parse_calculatesCountdownFromDispatchDeadlineTimestampSecondsNumber() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "dispatch_deadline" to 4102444800.0,
            ),
            overlayId = "dispatch_deadline_timestamp_seconds_number",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        val countdownText = content.taskCard?.countdownText.orEmpty()

        assertTrue(countdownText.startsWith("剩余 "))
        assertTrue(countdownText.contains("天"))
    }

    @Test
    fun parse_calculatesCountdownFromDispatchDeadlineAtAliasTimestampSecondsNumber() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "dispatch_deadline_at" to 4102444800.0,
            ),
            overlayId = "dispatch_deadline_at_timestamp_seconds_number",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        val countdownText = content.taskCard?.countdownText.orEmpty()

        assertTrue(countdownText.startsWith("剩余 "))
        assertTrue(countdownText.contains("天"))
    }

    @Test
    fun parse_omitsCountdownWhenDispatchDeadlineMissing() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
            ),
            overlayId = "missing_dispatch_deadline",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertNull(content.taskCard?.countdownText)
    }

    @Test
    fun parse_mapsBackendKeepAliveDaysIntoDisplayText() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "show_panel",
                "stage" to "publish_success",
                "keep_alive_days" to 10,
            ),
            overlayId = "backend_keep_alive_days",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("已检测到作品。请保持该作品在线 10 天，满足要求后任务才会达标。", content.message)
        assertEquals("请保持该作品在线 10 天", content.messageEmphasis)
    }

    @Test
    fun parse_formatsBackendVideoDurationAndNullSizeFields() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "video_duration_seconds" to 100,
                "video_size_bytes" to "null",
            ),
            overlayId = "backend_video_metadata",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("01:40", content.taskCard?.mediaPreview?.durationText)
        assertEquals("--", content.taskCard?.mediaPreview?.sizeText)
    }

    @Test
    fun parse_formatsStructuredVideoDurationAndSizeWhenTextFieldsMissing() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "video_duration" to 36,
                "video_size" to 12_582_912,
            ),
            overlayId = "structured_video_metadata",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("00:36", content.taskCard?.mediaPreview?.durationText)
        assertEquals("12M", content.taskCard?.mediaPreview?.sizeText)
    }

    @Test
    fun parse_acceptsFormattedStringsInStructuredVideoMetadataFields() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "video_duration" to "00:36",
                "video_size" to "12M",
            ),
            overlayId = "formatted_structured_video_metadata",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("00:36", content.taskCard?.mediaPreview?.durationText)
        assertEquals("12M", content.taskCard?.mediaPreview?.sizeText)
    }

    @Test
    fun parse_prefersExplicitDurationAndSizeTextOverStructuredVideoMetadata() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
                "duration_text" to "01:02",
                "size_text" to "9M",
                "video_duration" to 36,
                "video_size" to 12_582_912,
            ),
            overlayId = "explicit_video_metadata_text",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("01:02", content.taskCard?.mediaPreview?.durationText)
        assertEquals("9M", content.taskCard?.mediaPreview?.sizeText)
    }

    @Test
    fun parse_usesUnknownMetadataPlaceholdersWhenVideoMetadataMissing() {
        val state = PublishTaskOverlayPayloadParser.parse(
            mapOf(
                "action" to "request_choice",
                "stage" to "task_triggered",
            ),
            overlayId = "missing_video_metadata",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("--:--", content.taskCard?.mediaPreview?.durationText)
        assertEquals("--", content.taskCard?.mediaPreview?.sizeText)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsMissingStage() {
        PublishTaskOverlayPayloadParser.parse(emptyMap(), overlayId = "missing_stage")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parse_rejectsUnknownStage() {
        PublishTaskOverlayPayloadParser.parse(
            mapOf("stage" to "unknown_stage"),
            overlayId = "unknown_stage",
        )
    }

    @Test
    fun parse_rejectsDeprecatedPermissionStages() {
        listOf("checking_permission", "permission_required", "permission_granted").forEach { stage ->
            val result = runCatching {
                PublishTaskOverlayPayloadParser.parse(
                    mapOf("stage" to stage),
                    overlayId = "deprecated_permission_stage",
                )
            }

            assertTrue("$stage should be rejected", result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
