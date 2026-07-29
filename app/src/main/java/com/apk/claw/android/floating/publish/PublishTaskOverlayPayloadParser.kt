package com.apk.claw.android.floating.publish

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object PublishTaskOverlayPayloadParser {

    private val BUSINESS_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    fun parse(params: Map<String, Any>, overlayId: String): com.apk.claw.android.floating.model.FloatingOverlayUiState {
        val rawStage = optionalString(params, "stage")
        val stage = DouYinPublishTaskOverlayStage.fromParam(rawStage)
            ?: throw IllegalArgumentException("Missing or unsupported publish_task stage: ${rawStage.orEmpty()}")
        val legacyPromotionText = optionalString(params, "promotion_text").orEmpty()
        val legacyPromotionLines = legacyPromotionText.lines()
        val titleText = optionalString(params, "title")
            ?: legacyPromotionLines.firstOrNull()?.takeIf { legacyPromotionLines.size > 1 }
            ?: ""
        val descriptionText = optionalString(params, "description")
            ?: legacyPromotionLines.drop(1).joinToString("\n").takeIf { legacyPromotionLines.size > 1 }
            ?: legacyPromotionText
        return PublishTaskOverlayPresenter.present(
            overlayId = overlayId,
            stage = stage,
            payload = PublishTaskOverlayPayload(
                taskStatusText = optionalString(params, "task_status_text") ?: "待发布",
                countdownText = resolveDispatchDeadlineCountdown(params),
                videoUri = optionalString(params, "video_uri") ?: optionalString(params, "url") ?: "",
                videoCoverUrl = optionalString(params, "video_cover_url"),
                durationText = PublishMediaMetadataResolver.resolveDurationText(params),
                sizeText = PublishMediaMetadataResolver.resolveSizeText(params),
                titleText = titleText,
                descriptionText = descriptionText,
                hashtagsText = optionalString(params, "hashtags_text")
                    ?: optionalString(params, "hashtags")
                    ?: "",
                poiName = optionalString(params, "poi_name") ?: "",
                poiAddress = optionalString(params, "poi_address") ?: "",
                keepAliveDaysText = optionalString(params, "keep_alive_days_text")
                    ?: formatKeepAliveDays(params["keep_alive_days"])
                    ?: "X 天",
                downloadProgress = optionalFloatOrNull(params, "download_progress"),
                downloadProgressText = optionalString(params, "download_progress_text"),
                downloadFailed = optionalBoolean(params, "download_failed", false),
            ),
            confirmValue = optionalString(params, "confirm_value"),
            timeoutMs = optionalLong(params, "timeout_ms", 300_000L),
            autoDismissMs = optionalLongOrNull(params, "auto_dismiss_ms") ?: defaultAutoDismissMs(stage),
            taskId = optionalString(params, "task_id"),
            metadataJson = optionalString(params, "metadata_json"),
        )
    }

    private fun defaultAutoDismissMs(stage: DouYinPublishTaskOverlayStage): Long? {
        return when (stage) {
            DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF,
            DouYinPublishTaskOverlayStage.VERIFYING -> 2_000L
            else -> null
        }
    }

    private fun resolveDispatchDeadlineCountdown(params: Map<String, Any>): String? {
        val deadlineValue = params["dispatch_deadline"] ?: params["dispatch_deadline_at"]
        val deadline = parseDispatchDeadline(deadlineValue) ?: return null
        val duration = Duration.between(Instant.now(), deadline)
        if (duration.seconds < 60) return "即将截止"

        val totalMinutes = duration.toMinutes()
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> "剩余 ${days} 天 ${hours} 小时"
            hours > 0 -> "剩余 ${hours} 小时 ${minutes} 分钟"
            else -> "剩余 ${minutes} 分钟"
        }
    }

    private fun parseDispatchDeadline(value: Any?): Instant? {
        parseTimestampMillis(value)?.let { return Instant.ofEpochMilli(it) }
        val text = value?.toString()?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            ?: return null
        return parseInstantText(text)
    }

    private fun parseTimestampMillis(value: Any?): Long? {
        return when (value) {
            is Number -> normalizeTimestampMillis(value.toDouble(), value.toLong().toString().length)
            else -> {
                val text = value?.toString()?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    ?: return null
                val number = text.toDoubleOrNull() ?: return null
                normalizeTimestampMillis(number, text.substringBefore('.').length)
            }
        }
    }

    private fun normalizeTimestampMillis(number: Double, integerDigitCount: Int): Long? {
        if (!number.isFinite() || number <= 0) return null
        return if (integerDigitCount <= 10) {
            (number * 1000L).toLong()
        } else {
            number.toLong()
        }
    }

    private fun parseInstantText(text: String): Instant? {
        return runCatching { Instant.parse(text) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    .atZone(BUSINESS_ZONE)
                    .toInstant()
            }.getOrNull()
    }

    private fun formatKeepAliveDays(value: Any?): String? {
        val text = value?.toString()?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            ?: return null
        return when {
            text.endsWith("天") -> text
            text.toDoubleOrNull() != null -> "${text.removeSuffix(".0")} 天"
            else -> text
        }
    }

    private fun optionalString(params: Map<String, Any>, key: String): String? {
        return params[key]?.toString()?.takeIf { it.isNotBlank() }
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

    private fun optionalFloatOrNull(params: Map<String, Any>, key: String): Float? {
        val value = params[key] ?: return null
        return when (value) {
            is Number -> value.toFloat()
            else -> value.toString().toFloatOrNull()
        }?.coerceIn(0f, 1f)
    }

    private fun optionalBoolean(params: Map<String, Any>, key: String, defaultValue: Boolean): Boolean {
        val value = params[key] ?: return defaultValue
        return when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> value.toString().equals("true", ignoreCase = true)
        }
    }
}
