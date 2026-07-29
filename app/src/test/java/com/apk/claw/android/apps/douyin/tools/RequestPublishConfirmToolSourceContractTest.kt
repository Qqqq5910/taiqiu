package com.apk.claw.android.apps.douyin.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RequestPublishConfirmToolSourceContractTest {

    @Test
    fun source_setsTaskTriggeredBubbleBadgeForPublishConfirmationOverlay() {
        val source = requestConfirmSource()
        val triggerParamsBlock = triggerParamsBlock(source)

        assertTrue(triggerParamsBlock.contains("\"stage\" to \"task_triggered\""))
        assertTrue(triggerParamsBlock.contains("\"bubble_badge_res\" to \"task_triggered\""))
    }

    @Test
    fun source_passesTaskIdentityThroughPublishTaskUiParams() {
        val source = requestConfirmSource()

        assertTrue(source.contains("ToolParameter(\"task_id\""))
        assertTrue(source.contains("\"task_id\", \"metadata_json\""))
    }

    @Test
    fun source_passesBackendPublishTaskFieldsThroughPublishTaskUiParams() {
        val source = requestConfirmSource()

        assertTrue(source.contains("ToolParameter(\"dispatch_deadline\""))
        assertTrue(source.contains("ToolParameter(\"keep_alive_days\""))
        assertTrue(source.contains("ToolParameter(\"video_duration_seconds\""))
        assertTrue(source.contains("ToolParameter(\"video_size_bytes\""))
        assertTrue(source.contains("\"dispatch_deadline\", \"keep_alive_days\""))
        assertTrue(source.contains("\"video_duration_seconds\", \"video_size_bytes\""))
    }

    @Test
    fun source_declaresDispatchDeadlineAsUnixTimestampSecondsWithoutDateExample() {
        val source = requestConfirmSource()

        assertTrue(source.contains("ToolParameter(\"dispatch_deadline\", \"number\""))
        assertTrue(source.contains("秒级 Unix timestamp"))
        assertTrue(source.contains("原样传入，不要转换"))
        assertFalse(source.contains("2026-07-02T19:50"))
    }

    @Test
    fun source_taskTriggeredUsesThirtyMinuteTimeoutAndReturnsIdleTimeoutStatus() {
        val source = requestConfirmSource()
        val triggerParamsBlock = triggerParamsBlock(source)
        val helperSource = decisionFlowSource()

        assertTrue(helperSource.contains("DECISION_TIMEOUT_MS = 30 * 60 * 1000L"))
        assertTrue(triggerParamsBlock.contains("\"timeout_ms\" to PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS"))
        assertTrue(source.contains("triggerValue == \"timeout\""))
        assertTrue(source.contains("showIdleBubble(overlayTool)"))
        assertTrue(source.contains("\"status\" to \"task_confirm_timeout\""))
    }

    private fun requestConfirmSource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/RequestPublishConfirmTool.kt").readText()
    }

    private fun decisionFlowSource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/PublishTaskOverlayDecisionFlow.kt").readText()
    }

    private fun triggerParamsBlock(source: String): String {
        return Regex(
            "val triggerParams = mutableMapOf<String, Any>\\((.*?)\\n\\s*\\)",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }
}
