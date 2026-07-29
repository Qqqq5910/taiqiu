package com.apk.claw.android.floating.publish

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishTaskOverlayTestCatalogTest {

    @Test
    fun items_containsOnlyTiktokHandoffEntryForTiktokTransition() {
        val items = PublishTaskOverlayTestCatalog.items()
        val item = items.first { it.id == "tiktok_handoff" }

        assertEquals("抖音跳转", item.title)
        assertEquals(DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF, item.stage)
        assertEquals("show_panel", item.params["action"])
        assertEquals("publish_task", item.params["template"])
        assertEquals("tiktok_handoff", item.params["stage"])
        assertEquals(2_000L, item.params["auto_dismiss_ms"])
        assertFalse(items.any { it.id == "material_ready" || it.title == "素材下载完成" })
        assertFalse(items.any { it.id == "jumping_to_tiktok" || it.title == "抖音跳转中" })
        assertFalse(items.any { it.id == "tiktok_ready" || it.title == "抖音跳转成功" })
    }

    @Test
    fun items_containsTaskTriggeredBubbleBadgeEntry() {
        val item = PublishTaskOverlayTestCatalog.items().first { it.id == "task_triggered" }

        assertEquals("新任务提醒", item.title)
        assertEquals(DouYinPublishTaskOverlayStage.TASK_TRIGGERED, item.stage)
        assertEquals("request_choice", item.params["action"])
        assertEquals("publish_task", item.params["template"])
        assertEquals("task_triggered", item.params["stage"])
        assertEquals("task_triggered", item.params["bubble_badge_res"])
    }

    @Test
    fun items_containsVerificationReadyAndVerifyingEntries() {
        val items = PublishTaskOverlayTestCatalog.items()
        val verificationReady = items.first { it.id == "verification_ready" }
        assertEquals("启动检测", verificationReady.title)
        assertEquals(DouYinPublishTaskOverlayStage.VERIFICATION_READY, verificationReady.stage)
        assertEquals("request_choice", verificationReady.params["action"])
        assertEquals("publish_task", verificationReady.params["template"])
        assertEquals("verification_ready", verificationReady.params["stage"])
        assertEquals(30_000, verificationReady.params["timeout_ms"])

        val verifying = items.first { it.id == "verifying" }
        assertEquals("检测中", verifying.title)
        assertEquals(DouYinPublishTaskOverlayStage.VERIFYING, verifying.stage)
        assertEquals("show_panel", verifying.params["action"])
        assertEquals("publish_task", verifying.params["template"])
        assertEquals("verifying", verifying.params["stage"])
        assertEquals(2_000L, verifying.params["auto_dismiss_ms"])
    }

    @Test
    fun items_containsDownloadFailedRetryPanelEntry() {
        val item = PublishTaskOverlayTestCatalog.items().first { it.id == "download_failed" }

        assertEquals("下载失败", item.title)
        assertEquals(DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED, item.stage)
        assertEquals("request_choice", item.params["action"])
        assertEquals("publish_task", item.params["template"])
        assertEquals("download_failed", item.params["stage"])
        assertEquals(true, item.params["download_failed"])
        assertEquals("retry_download", item.params["confirm_value"])
        assertTrue(PublishTaskOverlayTestCatalog.items().any { it.title == "下载失败" })
    }

    @Test
    fun items_containsRetryableAndFinalFailedEntries() {
        val items = PublishTaskOverlayTestCatalog.items()

        val retryable = items.first { it.id == "verification_failed_retryable" }
        assertEquals("检测失败（可重试）", retryable.title)
        assertEquals(DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE, retryable.stage)
        assertEquals("request_choice", retryable.params["action"])
        assertEquals("publish_task", retryable.params["template"])
        assertEquals("verification_failed_retryable", retryable.params["stage"])
        assertEquals("restart_verification", retryable.params["confirm_value"])
        assertEquals(30_000, retryable.params["timeout_ms"])

        val finalFailed = items.first { it.id == "publish_failed" }
        assertEquals("发布失败", finalFailed.title)
        assertEquals(DouYinPublishTaskOverlayStage.PUBLISH_FAILED, finalFailed.stage)
        assertEquals("show_panel", finalFailed.params["action"])
        assertEquals("publish_task", finalFailed.params["template"])
        assertEquals("publish_failed", finalFailed.params["stage"])
        assertFalse(finalFailed.params.containsKey("confirm_value"))
    }

    @Test
    fun items_excludesDeprecatedPermissionStageEntriesAndVariants() {
        val ids = PublishTaskOverlayTestCatalog.items().map { it.id }

        assertFalse(ids.contains("checking_permission"))
        assertFalse(ids.contains("permission_required"))
        assertFalse(ids.contains("permission_granted"))
        assertFalse(ids.contains("permission_required_douyin_failed"))
        assertFalse(ids.contains("permission_required_other_failed"))
    }
}
