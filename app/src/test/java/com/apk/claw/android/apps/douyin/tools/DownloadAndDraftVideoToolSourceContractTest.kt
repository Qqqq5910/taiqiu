package com.apk.claw.android.apps.douyin.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadAndDraftVideoToolSourceContractTest {

    @Test
    fun source_downloadToolPassesTaskIdentityThroughPublishTaskUiParams() {
        val source = downloadVideoSource()

        assertTrue(source.contains("ToolParameter(\"task_id\""))
        assertTrue(source.contains("ToolParameter(\"metadata_json\""))
        assertTrue(source.contains("\"task_id\", \"metadata_json\""))
    }

    @Test
    fun source_fillDraftToolPassesTaskIdentityThroughPublishTaskUiParams() {
        val source = fillDraftAndConfirmPublishSource()

        assertTrue(source.contains("ToolParameter(\"task_id\""))
        assertTrue(source.contains("ToolParameter(\"metadata_json\""))
        assertTrue(source.contains("\"task_id\", \"metadata_json\""))
    }

    @Test
    fun source_publishReminderUsesThirtyMinuteTimeoutAndRetriesOnTimeout() {
        val source = fillDraftAndConfirmPublishSource()
        val helperSource = File("src/main/java/com/apk/claw/android/apps/douyin/tools/PublishTaskOverlayDecisionFlow.kt").readText()

        assertTrue(helperSource.contains("DECISION_TIMEOUT_MS = 30 * 60 * 1000L"))
        assertTrue(source.contains("reminderParams[\"timeout_ms\"] = PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS"))
        assertTrue(source.contains("reminderValue == \"timeout\""))
        assertTrue(source.contains("waitForRetryableFailureAction"))
        assertTrue(source.contains("PublishTaskOverlayDecisionFlow.RetryableFailureAction.RESTART_VERIFICATION"))
        assertTrue(source.contains("\"status\" to \"publish_done\""))
        assertTrue(source.contains("verificationFailedResult"))
        assertTrue(helperSource.contains("\"status\" to \"verification_failed\""))
    }

    @Test
    fun source_publishFlowToolsDeclareDispatchDeadlineAsUnixTimestampSecondsWithoutDateExample() {
        listOf(downloadVideoSource(), fillDraftAndConfirmPublishSource()).forEach { source ->
            assertTrue(source.contains("ToolParameter(\"dispatch_deadline\", \"number\""))
            assertTrue(source.contains("秒级 Unix timestamp"))
            assertTrue(source.contains("原样传入，不要转换"))
            assertFalse(source.contains("2026-07-02T19:50"))
        }
    }

    @Test
    fun source_downloadToolShowsTiktokHandoffAfterMediaLibraryRefreshBeforeReturningDone() {
        val source = downloadVideoSource()

        val mediaRefreshDelayIndex = source.indexOf("delay(5000L)")
        val handoffStageIndex = source.indexOf("handoffParams[\"stage\"] = \"tiktok_handoff\"")
        val handoffAutoDismissIndex = source.indexOf("handoffParams[\"auto_dismiss_ms\"] = 2000L")
        val handoffDelayIndex = source.indexOf("delay(2000L)", startIndex = handoffStageIndex.coerceAtLeast(0))
        val downloadDoneIndex = source.indexOf("\"status\" to \"download_done\"")

        assertTrue(mediaRefreshDelayIndex >= 0)
        assertTrue(handoffStageIndex > mediaRefreshDelayIndex)
        assertTrue(handoffAutoDismissIndex > handoffStageIndex)
        assertTrue(handoffDelayIndex > handoffStageIndex)
        assertTrue(downloadDoneIndex > handoffDelayIndex)
    }

    @Test
    fun source_fillDraftToolDoesNotShowTiktokHandoffAtEntry() {
        val source = fillDraftAndConfirmPublishSource()

        assertFalse(source.contains("handoffParams[\"stage\"] = \"tiktok_handoff\""))
        assertFalse(source.contains("delay(2000L) // 等待过渡动画"))
    }

    private fun downloadVideoSource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/DownloadVideoTool.kt").readText()
    }

    private fun fillDraftAndConfirmPublishSource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/FillDraftAndConfirmPublishTool.kt").readText()
    }
}
