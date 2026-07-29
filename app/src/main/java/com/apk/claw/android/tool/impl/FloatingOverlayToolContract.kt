package com.apk.claw.android.tool.impl

import com.apk.claw.android.R
import com.apk.claw.android.floating.model.FloatingOverlayBubbleBadge
import com.apk.claw.android.floating.model.FloatingOverlayStatus
import com.apk.claw.android.floating.model.FloatingOverlayUiState
import com.apk.claw.android.floating.publish.PublishTaskOverlayPayloadParser

object FloatingOverlayToolContract {

    const val ACTION_SHOW_BUBBLE = "show_bubble"
    const val ACTION_SHOW_PANEL = "show_panel"
    const val ACTION_REQUEST_CHOICE = "request_choice"
    const val ACTION_DISMISS = "dismiss"
    const val ACTION_RESET_IDLE = "reset_idle"

    fun parseAction(params: Map<String, Any>): String {
        val action = params["action"]?.toString()?.trim().orEmpty()
        if (action.isBlank()) throw IllegalArgumentException("Missing required parameter: action")
        if (action !in supportedActions) throw IllegalArgumentException("Unsupported floating_overlay action: $action")
        return action
    }

    fun parseState(params: Map<String, Any>, overlayId: String): FloatingOverlayUiState {
        val action = parseAction(params)
        val template = optionalString(params, "template")?.trim()?.lowercase()
        val bubbleBadge = parseBubbleBadge(params)
        if (template == "publish_task") {
            val publishTaskState = PublishTaskOverlayPayloadParser.parse(params, overlayId)
            return if (bubbleBadge != null) publishTaskState.copy(bubbleBadge = bubbleBadge) else publishTaskState
        }
        if (action == ACTION_SHOW_PANEL || action == ACTION_REQUEST_CHOICE) {
            throw IllegalArgumentException(
                "Generic floating_overlay panel is deprecated. Use template=\"publish_task\" with a valid stage for show_panel/request_choice."
            )
        }
        return FloatingOverlayUiState(
            overlayId = overlayId,
            status = FloatingOverlayStatus.from(params["status"]),
            bubbleVisible = true,
            panelVisible = false,
            bubbleBadge = bubbleBadge,
        )
    }

    private fun parseBubbleBadge(params: Map<String, Any>): FloatingOverlayBubbleBadge? {
        val resourceName = optionalString(params, "bubble_badge_res")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val iconRes = resolveDrawableResourceName(resourceName)
            ?: throw IllegalArgumentException("Unsupported bubble_badge_res drawable: $resourceName")
        return FloatingOverlayBubbleBadge(iconRes = iconRes)
    }

    private fun resolveDrawableResourceName(resourceName: String): Int? {
        return runCatching { R.drawable::class.java.getField(resourceName).getInt(null) }.getOrNull()
    }

    private fun optionalString(params: Map<String, Any>, key: String): String? = params[key]?.toString()

    private fun optionalInt(params: Map<String, Any>, key: String, defaultValue: Int): Int {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Number -> value.toInt()
            else -> value.toString().toIntOrNull() ?: defaultValue
        }
    }

    private fun optionalLong(params: Map<String, Any>, key: String, defaultValue: Long): Long {
        return optionalLongOrNull(params, key) ?: defaultValue
    }

    private fun optionalLongOrNull(params: Map<String, Any>, key: String): Long? {
        val value = params[key] ?: return null
        return when (value) {
            is Number -> value.toLong()
            else -> value.toString().toLongOrNull()
        }
    }

    private val supportedActions = setOf(
        ACTION_SHOW_BUBBLE,
        ACTION_SHOW_PANEL,
        ACTION_REQUEST_CHOICE,
        ACTION_DISMISS,
        ACTION_RESET_IDLE,
    )
}
