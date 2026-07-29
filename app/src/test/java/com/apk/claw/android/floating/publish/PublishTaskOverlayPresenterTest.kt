package com.apk.claw.android.floating.publish

import com.apk.claw.android.R
import com.apk.claw.android.floating.model.FloatingOverlayButtonStyle
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.model.FloatingOverlayStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishTaskOverlayPresenterTest {

    @Test
    fun present_generatesPublishTaskContentForEveryStage() {
        DouYinPublishTaskOverlayStage.entries.forEach { stage ->
            val state = PublishTaskOverlayPresenter.present(
                overlayId = stage.paramName,
                stage = stage,
                payload = PublishTaskOverlayPresenter.demoPayload(),
            )

            assertTrue(state.bubbleVisible)
            assertTrue(state.panelVisible)
            assertTrue(state.panelContent is FloatingOverlayPanelContent.PublishTask)
            assertEquals(stage, (state.panelContent as FloatingOverlayPanelContent.PublishTask).stage)
            assertEquals(387, state.preferredPanelWidthDp)
            assertNotNull(state.preferredPanelHeightDp)
        }
    }

    @Test
    fun silentIntro_matchesGitBackedIdlePanel() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "silent_intro",
            stage = DouYinPublishTaskOverlayStage.SILENT_INTRO,
            payload = PublishTaskOverlayPresenter.demoPayload(),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.INFO, state.status)
        assertEquals("Assistant", content.badgeText)
        assertEquals("Assistant", content.title)
        assertFalse(content.showHeaderMeta)
        assertEquals(132, state.preferredPanelHeightDp)
    }

    @Test
    fun taskTriggered_matchesFigmaStructureAndContent() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "task_triggered",
            stage = DouYinPublishTaskOverlayStage.TASK_TRIGGERED,
            payload = PublishTaskOverlayPresenter.demoPayload(),
            confirmValue = "confirm_dynamic",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask
        val taskCard = content.taskCard

        assertNotNull(taskCard)
        assertNull(state.primaryButton)
        assertFalse(content.showHeaderMeta)
        assertEquals(
            "你有一个新的待发布任务🔔\n点击下方确认发布按钮后，系统将自动开启发布流程。",
            content.message,
        )
        assertEquals(580, state.preferredPanelHeightDp)
        assertEquals(PublishTaskOverlayPresenter.demoPayload().videoUri, taskCard?.mediaPreview?.playableVideoUri)
        assertEquals("确认发布", taskCard?.footerPrimaryAction?.text)
        assertEquals("confirm_dynamic", taskCard?.footerPrimaryAction?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, taskCard?.footerPrimaryAction?.style)
        assertNull(state.bubbleBadge)
    }

    @Test
    fun publishReminder_matchesFigmaCtaRevealStates() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "publish_reminder",
            stage = DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            payload = PublishTaskOverlayPresenter.demoPayload(),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(140, state.bottomClearanceDp)
        assertFalse(content.showHeaderMeta)
        assertEquals("publish_reminder", content.overlayId)
        assertEquals(
            "内容已填充完成。请点击抖音右下方「发作品」按钮完成发布。发布成功后，记得回来确认哦。",
            content.message,
        )
        assertNull(content.trailingEmojiHint)
        assertEquals(R.drawable.publish_reminder_finger, content.trailingHintImageRes)
        assertEquals(3, content.trailingHintImageCount)
        assertTrue(content.trailingEmojiInitiallyVisible)
        assertFalse(content.primaryActionInitiallyVisible)
        assertEquals(10_000L, content.primaryActionRevealDelayMs)
        assertEquals("确认已完成发布", state.primaryButton?.text)
        assertEquals("publish_done", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
    }

    @Test
    fun verificationReady_matchesFigmaStartVerificationPanel() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "verification_ready",
            stage = DouYinPublishTaskOverlayStage.VERIFICATION_READY,
            payload = PublishTaskOverlayPresenter.demoPayload(),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.INFO, state.status)
        assertEquals(220, state.preferredPanelHeightDp)
        assertFalse(content.showHeaderMeta)
        assertEquals(
            "请确认作品已发布至你的抖音主页。并在30分钟内尽快点击启动检测，超时未检测，或检测失败，任务将会判定为不达标。",
            content.message,
        )
        assertEquals("任务待检测", content.processCard?.title)
        assertEquals(PublishTaskProcessCardStyle.DEFAULT, content.processCard?.style)
        assertEquals("启动检测", state.primaryButton?.text)
        assertEquals("start_verification", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
        assertEquals(R.drawable.badge_task_ready_to_check, state.bubbleBadge?.iconRes)
        assertNull(state.autoDismissMs)
    }

    @Test
    fun verifying_matchesFigmaDetectingPanel() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "verifying",
            stage = DouYinPublishTaskOverlayStage.VERIFYING,
            payload = PublishTaskOverlayPresenter.demoPayload(),
            autoDismissMs = 2_000L,
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.RUNNING, state.status)
        assertEquals(110, state.preferredPanelHeightDp)
        assertEquals(2_000L, state.autoDismissMs)
        assertFalse(content.showHeaderMeta)
        assertEquals("正在打开你的抖音主页并检测作品，期间请勿操作手机。", content.message)
        assertEquals("任务检测中...", content.processCard?.title)
        assertEquals(PublishTaskProcessCardStyle.VERIFYING, content.processCard?.style)
        assertEquals(R.drawable.badge_task_checking, state.bubbleBadge?.iconRes)
        assertNull(state.primaryButton)
    }

    @Test
    fun verificationFailedRetryable_matchesFigmaRestartPanel() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "verification_failed_retryable",
            stage = DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE,
            payload = PublishTaskOverlayPresenter.demoPayload(),
            confirmValue = "restart_verification",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.ERROR, state.status)
        assertEquals(384, state.preferredPanelHeightDp)
        assertEquals(R.drawable.badge_task_failed, state.bubbleBadge?.iconRes)
        assertFalse(content.showHeaderMeta)
        assertEquals("检测已超时或未通过检测，请重启检测。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals(R.drawable.task_check_failed_icon, content.taskCard?.statusIconRes)
        assertEquals(PublishTaskCardTone.ERROR, content.taskCard?.tone)
        assertNull(content.taskCard?.countdownText)
        assertNull(content.processCard)
        assertEquals("重启检测", state.primaryButton?.text)
        assertEquals("restart_verification", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
    }

    @Test
    fun publishFailed_matchesFinalFigmaPanelWithoutRetry() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "publish_failed",
            stage = DouYinPublishTaskOverlayStage.PUBLISH_FAILED,
            payload = PublishTaskOverlayPresenter.demoPayload(),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.ERROR, state.status)
        assertEquals(322, state.preferredPanelHeightDp)
        assertEquals(R.drawable.badge_task_failed, state.bubbleBadge?.iconRes)
        assertFalse(content.showHeaderMeta)
        assertEquals("暂未检测到相关作品，当前任务不达标。", content.message)
        assertEquals("任务不达标", content.taskCard?.statusText)
        assertEquals(R.drawable.task_check_failed_icon, content.taskCard?.statusIconRes)
        assertEquals(PublishTaskCardTone.ERROR, content.taskCard?.tone)
        assertNull(content.taskCard?.countdownText)
        assertNull(content.processCard)
        assertNull(state.primaryButton)
    }

    @Test
    fun publishSuccess_matchesFigmaCopyAndKeepsDaysCustomizable() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "publish_success",
            stage = DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS,
            payload = PublishTaskOverlayPresenter.demoPayload(keepAliveDaysText = "7"),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.SUCCESS, state.status)
        assertEquals(402, state.preferredPanelHeightDp)
        assertFalse(content.showHeaderMeta)
        assertEquals("任务发布成功", content.title)
        assertEquals(
            "已检测到作品。请保持该作品在线 7 天，满足要求后任务才会达标。",
            content.message,
        )
        assertEquals("请保持该作品在线 7 天", content.messageEmphasis)
        assertEquals("任务发布成功", content.taskCard?.statusText)
        assertEquals(R.drawable.task_done, content.taskCard?.statusIconRes)
        assertEquals(PublishTaskCardTone.SUCCESS, content.taskCard?.tone)
        assertNull(content.taskCard?.countdownText)
        assertEquals("我知道了", state.primaryButton?.text)
        assertEquals("publish_success_acknowledged", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
        assertNull(state.bubbleBadge)
    }

    @Test
    fun downloadingMaterial_matchesFigmaProgressCardAndUsesDownloadingBubbleBadge() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "downloading_material",
            stage = DouYinPublishTaskOverlayStage.DOWNLOADING_MATERIAL,
            payload = PublishTaskOverlayPresenter.demoPayload(downloadProgress = 0.3f),
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.RUNNING, state.status)
        assertEquals(136, state.preferredPanelHeightDp)
        assertEquals(R.drawable.material_downloading, state.bubbleBadge?.iconRes)
        assertEquals("素材打包下载中(30%)", content.processCard?.title)
        assertEquals(0.3f, content.processCard?.progress)
        assertEquals(PublishTaskCardTone.NEUTRAL, content.processCard?.tone)
    }

    @Test
    fun tiktokHandoff_matchesFigmaPanelAndAutoDismisses() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "tiktok_handoff",
            stage = DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF,
            payload = PublishTaskOverlayPresenter.demoPayload(),
            autoDismissMs = 2_000L,
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.RUNNING, state.status)
        assertEquals(136, state.preferredPanelHeightDp)
        assertEquals(2_000L, state.autoDismissMs)
        assertEquals(R.drawable.bage_tiktok, state.bubbleBadge?.iconRes)
        assertEquals(
            "素材已下载完成，正在打开抖音，并自动填写内容，期间请勿操作手机。",
            content.message,
        )
        assertEquals(R.drawable.task_tiktok, content.processCard?.iconRes)
        assertEquals("打开抖音，内容填写中...", content.processCard?.title)
        assertEquals(PublishTaskCardTone.NEUTRAL, content.processCard?.tone)
        assertEquals(PublishTaskProcessCardStyle.TIKTOK_HANDOFF, content.processCard?.style)
        assertNull(content.processCard?.progress)
    }

    @Test
    fun downloadFailed_matchesFigmaRetryPanelAndUsesFailedBadges() {
        val state = PublishTaskOverlayPresenter.present(
            overlayId = "download_failed",
            stage = DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED,
            payload = PublishTaskOverlayPresenter.demoPayload(downloadFailed = true),
            confirmValue = "retry_download",
        )
        val content = state.panelContent as FloatingOverlayPanelContent.PublishTask

        assertEquals(FloatingOverlayStatus.ERROR, state.status)
        assertEquals(180, state.preferredPanelHeightDp)
        assertEquals(R.drawable.downloading_error, state.bubbleBadge?.iconRes)
        assertEquals("素材下载失败，请点击重新下载。", content.message)
        assertEquals(R.drawable.download_failed, content.processCard?.iconRes)
        assertEquals("下载失败", content.processCard?.title)
        assertEquals(PublishTaskCardTone.ERROR, content.processCard?.tone)
        assertEquals("重新下载", state.primaryButton?.text)
        assertEquals("retry_download", state.primaryButton?.value)
        assertEquals(FloatingOverlayButtonStyle.PRIMARY, state.primaryButton?.style)
    }
}
