package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.FloatingOverlayTool

internal object PublishTaskOverlayDecisionFlow {
    const val DECISION_TIMEOUT_MS = 30 * 60 * 1000L
    const val TERMINAL_FAILURE_AUTO_IDLE_MS = 5 * 60 * 1000L

    enum class RetryableFailureAction {
        RESTART_VERIFICATION,
        TERMINAL_FAILURE,
    }

    fun waitForRetryableFailureAction(
        overlayTool: FloatingOverlayTool,
        uiParams: Map<String, Any>,
    ): RetryableFailureAction {
        val taskKey = PublishTaskUiPayloadStore.resolveTaskKey(
            explicitTaskId = uiParams["task_id"]?.toString(),
            metadataJson = uiParams["metadata_json"]?.toString(),
        )
        val failedParams = PublishTaskUiPayloadStore.mergeForDisplay(taskKey, uiParams)
            .toMutableMap()
        failedParams["action"] = "request_choice"
        failedParams["stage"] = "verification_failed_retryable"
        failedParams["confirm_value"] = "restart_verification"
        failedParams["timeout_ms"] = DECISION_TIMEOUT_MS

        val failedResult = overlayTool.execute(failedParams)
        if (!failedResult.isSuccess) {
            return RetryableFailureAction.TERMINAL_FAILURE
        }

        val failedValue = (failedResult.data as? Map<*, *>)?.get("result")?.toString()
        return if (failedValue == "restart_verification") {
            RetryableFailureAction.RESTART_VERIFICATION
        } else {
            RetryableFailureAction.TERMINAL_FAILURE
        }
    }

    fun showTerminalFailure(
        overlayTool: FloatingOverlayTool,
        uiParams: Map<String, Any>,
    ) {
        val taskKey = PublishTaskUiPayloadStore.resolveTaskKey(
            explicitTaskId = uiParams["task_id"]?.toString(),
            metadataJson = uiParams["metadata_json"]?.toString(),
        )
        val finalFailParams = PublishTaskUiPayloadStore.mergeForDisplay(taskKey, uiParams)
            .toMutableMap()
        finalFailParams["action"] = "show_panel"
        finalFailParams["stage"] = "publish_failed"
        finalFailParams["auto_dismiss_ms"] = TERMINAL_FAILURE_AUTO_IDLE_MS
        overlayTool.execute(finalFailParams)
    }

    fun showIdleBubble(overlayTool: FloatingOverlayTool) {
        overlayTool.execute(mapOf("action" to "reset_idle"))
    }

    fun verificationFailedResult(message: String): ToolResult {
        return ToolResult.success(
            mapOf(
                "status" to "verification_failed",
                "message" to message,
            ),
        )
    }
}
