package com.apk.claw.android.floating.publish

import android.media.MediaMetadataRetriever
import com.apk.claw.android.utils.XLog
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

object PublishMediaMetadataResolver {
    const val UNKNOWN_DURATION_TEXT = "--:--"
    const val UNKNOWN_SIZE_TEXT = "--"

    private const val TAG = "PublishMediaMetadata"
    private const val BYTES_PER_KB = 1024.0
    private const val BYTES_PER_MB = 1024.0 * 1024.0
    private const val BYTES_PER_GB = 1024.0 * 1024.0 * 1024.0

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    fun resolveDurationText(params: Map<String, Any>): String {
        return optionalString(params, "duration_text")
            ?: formatDurationValue(params, "video_duration")
            ?: formatDurationValue(params, "video_duration_seconds")
            ?: formatDurationValue(params, "duration")
            ?: UNKNOWN_DURATION_TEXT
    }

    fun resolveSizeText(params: Map<String, Any>): String {
        return optionalString(params, "size_text")
            ?: formatSizeValue(params, "video_size")
            ?: formatSizeValue(params, "video_size_bytes")
            ?: formatSizeValue(params, "size")
            ?: UNKNOWN_SIZE_TEXT
    }

    fun fillMissingMetadata(
        params: MutableMap<String, Any>,
        remoteUrl: String? = null,
        localFilePath: String? = null,
    ) {
        if (optionalString(params, "duration_text") == null && structuredDuration(params) == null) {
            val durationText = localFilePath?.let(::readLocalDurationText)
                ?: remoteUrl?.let(::readRemoteDurationText)
            if (!durationText.isNullOrBlank()) {
                params["duration_text"] = durationText
            }
        }

        if (optionalString(params, "size_text") == null && structuredSize(params) == null) {
            val sizeText = localFilePath?.let(::readLocalSizeText)
                ?: remoteUrl?.let(::readRemoteSizeText)
            if (!sizeText.isNullOrBlank()) {
                params["size_text"] = sizeText
            }
        }
    }

    private fun structuredDuration(params: Map<String, Any>): Double? {
        return optionalNumber(params, "video_duration")
            ?: optionalNumber(params, "video_duration_seconds")
            ?: optionalNumber(params, "duration")
    }

    private fun structuredSize(params: Map<String, Any>): Double? {
        return optionalNumber(params, "video_size")
            ?: optionalNumber(params, "video_size_bytes")
            ?: optionalNumber(params, "size")
    }

    private fun readLocalDurationText(filePath: String): String? {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()
                durationMs?.let { formatDurationMilliseconds(it) }
            } finally {
                retriever.release()
            }
        }.onFailure { XLog.w(TAG, "读取本地视频时长失败: ${it.message}") }.getOrNull()
    }

    private fun readRemoteDurationText(url: String): String? {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(url, mapOf("User-Agent" to "Mozilla/5.0"))
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull()
                durationMs?.let { formatDurationMilliseconds(it) }
            } finally {
                retriever.release()
            }
        }.onFailure { XLog.w(TAG, "读取远程视频时长失败: ${it.message}") }.getOrNull()
    }

    private fun readLocalSizeText(filePath: String): String? {
        val file = File(filePath)
        return file.takeIf { it.exists() && it.length() > 0L }?.length()?.toDouble()?.let(::formatSize)
    }

    private fun readRemoteSizeText(url: String): String? {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", "Mozilla/5.0")
                .build()
            httpClient.newCall(request).execute().use { response ->
                response.takeIf { it.isSuccessful }
                    ?.header("Content-Length")
                    ?.toDoubleOrNull()
                    ?.let(::formatSize)
            }
        }.onFailure { XLog.w(TAG, "读取远程视频大小失败: ${it.message}") }.getOrNull()
    }

    private fun formatDurationValue(params: Map<String, Any>, key: String): String? {
        val rawText = optionalString(params, key) ?: return null
        return optionalNumber(params, key)?.let(::formatDuration)
            ?: rawText.takeIf { it.contains(":") }
    }

    private fun formatSizeValue(params: Map<String, Any>, key: String): String? {
        val rawText = optionalString(params, key) ?: return null
        return optionalNumber(params, key)?.let(::formatSize)
            ?: rawText.takeIf { it.any(Char::isLetter) }
    }

    private fun formatDuration(rawValue: Double): String? {
        val value = rawValue.takeIf { it > 0 } ?: return null
        return if (value >= 10_000) {
            formatDurationMilliseconds(value)
        } else {
            formatDurationSeconds(value)
        }
    }

    private fun formatDurationMilliseconds(milliseconds: Double): String? {
        return formatDurationSeconds(milliseconds / 1000.0)
    }

    private fun formatDurationSeconds(secondsValue: Double): String? {
        val totalSeconds = secondsValue.toLong().takeIf { it > 0 } ?: return null
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%02d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    private fun formatSize(rawBytes: Double?): String? {
        val bytes = rawBytes?.takeIf { it > 0 } ?: return null
        return when {
            bytes >= BYTES_PER_GB -> formatDecimal(bytes / BYTES_PER_GB, "G")
            bytes >= BYTES_PER_MB -> formatDecimal(bytes / BYTES_PER_MB, "M")
            bytes >= BYTES_PER_KB -> formatDecimal(bytes / BYTES_PER_KB, "KB")
            else -> "${bytes.toLong()}B"
        }
    }

    private fun formatDecimal(value: Double, unit: String): String {
        val rounded = kotlin.math.round(value * 10) / 10
        return if (rounded % 1.0 == 0.0) {
            "${rounded.toLong()}$unit"
        } else {
            "%.1f%s".format(rounded, unit)
        }
    }

    private fun optionalString(params: Map<String, Any>, key: String): String? {
        return params[key]?.toString()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }

    private fun optionalNumber(params: Map<String, Any>, key: String): Double? {
        val value = params[key] ?: return null
        return when (value) {
            is Number -> value.toDouble()
            else -> value.toString().takeIf { !it.equals("null", ignoreCase = true) }?.toDoubleOrNull()
        }
    }
}
