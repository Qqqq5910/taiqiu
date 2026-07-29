package com.apk.claw.android.tool.impl

import com.apk.claw.android.R
import com.apk.claw.android.floating.model.FloatingOverlayButtonStyle
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.model.FloatingOverlayStatus
import com.apk.claw.android.floating.publish.DouYinPublishTaskOverlayStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayToolContractTest {

    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsShowPanelWithoutPublishTaskTemplate() {
        FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "title" to "确认操作",
                "message" to "是否继续执行？",
            ),
            overlayId = "overlay_generic_panel",
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsRequestChoiceWithoutPublishTaskTemplate() {
        FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "title" to "确认操作",
                "message" to "是否继续执行？",
                "primary_text" to "继续",
            ),
            overlayId = "overlay_generic_choice",
        )
    }

    @Test
    fun parseState_buildsBubbleOnlyStateForShowBubbleAction() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_bubble",
                "status" to "running",
                "bubble_visible" to true,
            ),
            overlayId = "overlay_bubble",
        )

        assertEquals(FloatingOverlayStatus.RUNNING, state.status)
        assertTrue(state.bubbleVisible)
        assertFalse(state.panelVisible)
        assertNull(state.primaryButton)
        assertNull(state.secondaryButton)
        assertNull(state.bubbleBadge)
        assertNull(state.panelContent)
    }

    @Test
    fun parseState_showBubbleHidesOnlyPanelAndKeepsBubbleVisible() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_bubble",
                "bubble_visible" to false,
            ),
            overlayId = "overlay_bubble_only",
        )

        assertTrue(state.bubbleVisible)
        assertFalse(state.panelVisible)
        assertNull(state.panelContent)
    }

    @Test
    fun parseAction_acceptsDismissAsPanelOnlyCompatibilityAction() {
        val action = FloatingOverlayToolContract.parseAction(mapOf("action" to "dismiss"))

        assertEquals(FloatingOverlayToolContract.ACTION_DISMISS, action)
    }

    @Test
    fun parseState_supportsPublishTaskTemplate() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "task_triggered",
                "description" to "探店文案",
                "hashtags" to "#美食 #探店",
                "poi_name" to "茶百道",
                "poi_address" to "成都市成华区",
                "video_cover_url" to "https://example.com/cover.jpg",
                "confirm_value" to "custom_confirm",
                "timeout_ms" to 12345,
                "auto_dismiss_ms" to 2345,
                "metadata_json" to "{\"source\":\"publish\"}",
            ),
            overlayId = "publish_task",
        )

        assertTrue(state.panelContent is FloatingOverlayPanelContent.PublishTask)
        assertNull(state.primaryButton)
        assertEquals(12345L, state.timeoutMs)
        assertEquals(2345L, state.autoDismissMs)
        assertEquals("{\"source\":\"publish\"}", state.metadataJson)
        assertNull(state.bubbleBadge)
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals("探店文案", content.taskCard?.descriptionRow?.value)
        assertEquals("https://example.com/cover.jpg", content.taskCard?.mediaPreview?.preferredCoverUrl)
        assertEquals("custom_confirm", content.taskCard?.footerPrimaryAction?.value)
    }

    @Test
    fun parseState_supportsPublishTaskDownloadProgressAndDownloadingBadge() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "downloading_material",
                "download_progress" to 0.3,
                "download_progress_text" to "素材打包下载中(30%)",
            ),
            overlayId = "publish_download_progress",
        )

        assertEquals(com.apk.claw.android.R.drawable.material_downloading, state.bubbleBadge?.iconRes)
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals("素材打包下载中(30%)", content.processCard?.title)
        assertEquals(0.3f, content.processCard?.progress)
    }

    @Test
    fun parseState_supportsPublishTaskTiktokHandoffBadgeAndDefaultAutoDismiss() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "tiktok_handoff",
            ),
            overlayId = "publish_tiktok_handoff",
        )

        assertEquals(com.apk.claw.android.R.drawable.bage_tiktok, state.bubbleBadge?.iconRes)
        assertEquals(2_000L, state.autoDismissMs)
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals("素材已下载完成，正在打开抖音，并自动填写内容，期间请勿操作手机。", content.message)
        assertEquals("打开抖音，内容填写中...", content.processCard?.title)
    }

    @Test
    fun parseState_supportsPublishReminderFigmaCtaRevealContract() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "publish_reminder",
            ),
            overlayId = "publish_reminder",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("publish_reminder", content.overlayId)
        assertEquals(140, state.bottomClearanceDp)
        assertFalse(content.showHeaderMeta)
        assertEquals("内容已填充完成。请点击抖音右下方「发作品」按钮完成发布。发布成功后，记得回来确认哦。", content.message)
        assertEquals("确认已完成发布", state.primaryButton?.text)
        assertEquals("publish_done", state.primaryButton?.value)
        assertFalse(content.primaryActionInitiallyVisible)
        assertEquals(10_000L, content.primaryActionRevealDelayMs)
        assertNull(content.trailingEmojiHint)
        assertEquals(R.drawable.publish_reminder_finger, content.trailingHintImageRes)
        assertEquals(3, content.trailingHintImageCount)
        assertTrue(content.trailingEmojiInitiallyVisible)
    }

    @Test
    fun parseState_supportsVerificationReadyFigmaStartVerificationContract() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "verification_ready",
            ),
            overlayId = "verification_ready",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("verification_ready", content.overlayId)
        assertFalse(content.showHeaderMeta)
        assertEquals(220, state.preferredPanelHeightDp)
        assertEquals("请确认作品已发布至你的抖音主页。并在30分钟内尽快点击启动检测，超时未检测，或检测失败，任务将会判定为不达标。", content.message)
        assertEquals("任务待检测", content.processCard?.title)
        assertEquals("启动检测", state.primaryButton?.text)
        assertEquals("start_verification", state.primaryButton?.value)
        assertEquals(com.apk.claw.android.R.drawable.badge_task_ready_to_check, state.bubbleBadge?.iconRes)
        assertNull(state.autoDismissMs)
    }

    @Test
    fun parseState_supportsVerifyingFigmaPanelAndDefaultAutoDismiss() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "verifying",
            ),
            overlayId = "verifying",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals("verifying", content.overlayId)
        assertFalse(content.showHeaderMeta)
        assertEquals(110, state.preferredPanelHeightDp)
        assertEquals(2_000L, state.autoDismissMs)
        assertEquals("正在打开你的抖音主页并检测作品，期间请勿操作手机。", content.message)
        assertEquals("任务检测中...", content.processCard?.title)
        assertEquals(com.apk.claw.android.R.drawable.badge_task_checking, state.bubbleBadge?.iconRes)
        assertNull(state.primaryButton)
    }

    @Test
    fun parseState_supportsPublishTaskDownloadFailedRetryPanel() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "download_failed",
                "confirm_value" to "retry_download",
                "download_failed" to true,
            ),
            overlayId = "publish_download_failed",
        )

        assertEquals(com.apk.claw.android.R.drawable.downloading_error, state.bubbleBadge?.iconRes)
        assertEquals("重新下载", state.primaryButton?.text)
        assertEquals("retry_download", state.primaryButton?.value)
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        assertEquals("素材下载失败，请点击重新下载。", content.message)
        assertEquals("下载失败", content.processCard?.title)
    }

    @Test
    fun parseState_rejectsDeprecatedPermissionStages() {
        listOf("checking_permission", "permission_required", "permission_granted").forEach { deprecatedStage ->
            val result = runCatching {
                FloatingOverlayToolContract.parseState(
                    mapOf(
                        "action" to "show_panel",
                        "template" to "publish_task",
                        "stage" to deprecatedStage,
                    ),
                    overlayId = "publish_task",
                )
            }

            assertTrue("$deprecatedStage should be rejected", result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test
    fun parseState_supportsVerificationFailedRetryableRestartContract() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "verification_failed_retryable",
                "confirm_value" to "restart_verification",
            ),
            overlayId = "verification_failed_retryable",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(384, state.preferredPanelHeightDp)
        assertEquals(com.apk.claw.android.R.drawable.badge_task_failed, state.bubbleBadge?.iconRes)
        assertEquals("检测已超时或未通过检测，请重启检测。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals(com.apk.claw.android.R.drawable.task_check_failed_icon, content.taskCard?.statusIconRes)
        assertEquals("重启检测", state.primaryButton?.text)
        assertEquals("restart_verification", state.primaryButton?.value)
        assertNull(content.processCard)
    }

    @Test
    fun parseState_supportsPublishFailedFinalContractWithoutRetry() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "publish_failed",
            ),
            overlayId = "publish_failed",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(322, state.preferredPanelHeightDp)
        assertEquals(com.apk.claw.android.R.drawable.badge_task_failed, state.bubbleBadge?.iconRes)
        assertEquals("暂未检测到相关作品，当前任务不达标。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals(com.apk.claw.android.R.drawable.task_check_failed_icon, content.taskCard?.statusIconRes)
        assertNull(state.primaryButton)
        assertNull(content.processCard)
    }

    @Test
    fun parseState_supportsPublishSuccessFigmaCopyAndCustomKeepAliveDays() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "publish_success",
                "keep_alive_days_text" to "21",
            ),
            overlayId = "publish_success",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(false, content.showHeaderMeta)
        assertEquals(402, state.preferredPanelHeightDp)
        assertEquals(
            "已检测到作品。请保持该作品在线 21 天，满足要求后任务才会达标。",
            content.message,
        )
        assertEquals("请保持该作品在线 21 天", content.messageEmphasis)
        assertEquals("任务发布成功", content.taskCard?.statusText)
        assertEquals(com.apk.claw.android.R.drawable.task_done, content.taskCard?.statusIconRes)
        assertEquals("我知道了", state.primaryButton?.text)
        assertEquals("publish_success_acknowledged", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
    }

    @Test
    fun parseState_supportsExplicitBubbleBadgeResourceName() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_bubble",
                "bubble_badge_res" to "task_triggered",
            ),
            overlayId = "overlay_badge_explicit",
        )

        assertEquals(com.apk.claw.android.R.drawable.task_triggered, state.bubbleBadge?.iconRes)
    }

    @Test
    fun parseState_supportsExplicitBubbleBadgeResourceNameForPublishTaskTemplate() {
        val state = FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "request_choice",
                "template" to "publish_task",
                "stage" to "task_triggered",
                "bubble_badge_res" to "task_triggered",
            ),
            overlayId = "overlay_publish_badge_explicit",
        )

        assertEquals(com.apk.claw.android.R.drawable.task_triggered, state.bubbleBadge?.iconRes)
    }
    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsUnknownBubbleBadgeResourceName() {
        FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_bubble",
                "bubble_badge_res" to "missing_badge_res",
            ),
            overlayId = "overlay_invalid_badge",
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsPublishTaskTemplateWithoutStage() {
        FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
            ),
            overlayId = "publish_task",
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsUnknownPublishTaskStage() {
        FloatingOverlayToolContract.parseState(
            mapOf(
                "action" to "show_panel",
                "template" to "publish_task",
                "stage" to "jumping_to_target_app",
            ),
            overlayId = "publish_task",
        )
    }

    @Test
    fun parseState_rejectsLegacyTiktokHandoffStages() {
        listOf("material_ready", "jumping_to_tiktok", "tiktok_ready").forEach { legacyStage ->
            val result = runCatching {
                FloatingOverlayToolContract.parseState(
                    mapOf(
                        "action" to "show_panel",
                        "template" to "publish_task",
                        "stage" to legacyStage,
                    ),
                    overlayId = "publish_task",
                )
            }

            assertTrue("$legacyStage should be rejected", result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseState_rejectsUnsupportedAction() {
        FloatingOverlayToolContract.parseState(
            mapOf("action" to "unknown"),
            overlayId = "overlay_invalid",
        )
    }
}
