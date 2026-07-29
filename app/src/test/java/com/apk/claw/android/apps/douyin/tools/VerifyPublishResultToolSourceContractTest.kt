package com.apk.claw.android.apps.douyin.tools

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VerifyPublishResultToolSourceContractTest {

    @Test
    fun source_verificationReadyUsesThirtyMinuteTimeoutAndRetriesOnTimeout() {
        val source = verifySource()
        val helperSource = decisionFlowSource()

        assertTrue(helperSource.contains("DECISION_TIMEOUT_MS = 30 * 60 * 1000L"))
        assertTrue(source.contains("readyParams[\"timeout_ms\"] = PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS"))
        assertTrue(source.contains("readyValue == \"timeout\""))
        assertTrue(source.contains("waitForRetryableFailureAction"))
        assertTrue(source.contains("PublishTaskOverlayDecisionFlow.RetryableFailureAction.RESTART_VERIFICATION"))
    }

    @Test
    fun source_resultPanelsRecoverCachedPublishTaskMediaPayload() {
        val source = verifySource()
        val helperSource = decisionFlowSource()

        assertTrue(source.contains("ToolParameter(\"url\""))
        assertTrue(source.contains("ToolParameter(\"duration_text\""))
        assertTrue(source.contains("ToolParameter(\"size_text\""))
        assertTrue(source.contains("PublishTaskUiPayloadStore.merge(taskKey, uiParams)"))
        assertTrue(source.contains("PublishTaskUiPayloadStore.mergeForDisplay(taskKey, uiParams)"))
        assertTrue(source.contains("successParams[\"stage\"] = \"publish_success\""))
        assertTrue(source.contains("PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, uiParams)"))
        assertTrue(helperSource.contains("PublishTaskUiPayloadStore.mergeForDisplay(taskKey, uiParams)"))
    }

    @Test
    fun source_retryableFailureUsesThirtyMinuteTimeoutAndTerminalFailureAutoResetsToIdle() {
        val source = verifySource()
        val helperSource = decisionFlowSource()

        assertTrue(helperSource.contains("TERMINAL_FAILURE_AUTO_IDLE_MS = 5 * 60 * 1000L"))
        assertTrue(helperSource.contains("failedParams[\"timeout_ms\"] = DECISION_TIMEOUT_MS"))
        assertTrue(helperSource.contains("finalFailParams[\"auto_dismiss_ms\"] = TERMINAL_FAILURE_AUTO_IDLE_MS"))
        assertTrue(source.contains("waitForRetryableFailureAction"))
        assertTrue(source.contains("showTerminalFailure"))
    }

    private fun verifySource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/VerifyPublishResultTool.kt").readText()
    }

    private fun decisionFlowSource(): String {
        return File("src/main/java/com/apk/claw/android/apps/douyin/tools/PublishTaskOverlayDecisionFlow.kt").readText()
    }
}
