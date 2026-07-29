package com.apk.claw.android.tool.impl

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.model.DownloadProgressEvent
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.XLog
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 工业级视频/图片媒体下载工具，通过 MediaStore API 写入系统 Video 或 Images 表。
 * 视频保存到 Movies/CastBot，图片保存到 Pictures/CastBot，Insert 时置 IS_PENDING，
 * 下载完成后清除 Pending 状态并触发媒体扫描，确保抖音相册尽快可见。
 */
class DownloadMediaTool : BaseTool() {

    companion object {
        private const val TAG = "DownloadMediaTool"
        private const val VIDEO_RELATIVE_PATH = "Movies/CastBot"
        private const val IMAGE_RELATIVE_PATH = "Pictures/CastBot"

        private val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    override fun getName() = "download_media"

    override fun getDisplayName() = "媒体下载"

    override fun getDescriptionEN() =
        "Download a video or image from a URL and register it to the system MediaStore video or image table " +
            "(videos: Movies/CastBot, images: Pictures/CastBot), so apps like Douyin can read it from the album. " +
            "The same URL uses the same hashed filename and overwrites the old entry in this folder before downloading. " +
            "Required parameters: url (string)."

    override fun getDescriptionCN() =
        "通过 URL 下载视频或图片，按类型写入系统 MediaStore Video 或 Images 表（视频目录：Movies/CastBot，图片目录：Pictures/CastBot），" +
            "同一个 URL 使用固定 hash 文件名，下载前会覆盖本目录下旧的同名条目，抖音相册可尽快读取。必填参数：url。"

    override fun getParameters() = listOf(
        ToolParameter("url", "string", "视频或图片的下载 URL 链接", true)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val context = ClawApplication.instance

        val downloadUrl = requireString(params, "url")
        val downloadKey = hashUrl(downloadUrl)
        val fileName = buildFileName(downloadUrl, downloadKey)
        val mimeType = inferMimeType(fileName)


        try {
            val result = downloadViaMediaStore(context, downloadUrl, downloadKey, fileName, mimeType)

            return ToolResult.success(mapOf(
                "status" to "success",
                "download_status" to result.status,
                "file_path" to result.filePath,
                "file_name" to fileName,
                "download_key" to downloadKey,
                "folder" to result.folder,
                "media_type" to result.mediaType
            ))
        } catch (e: Exception) {
            XLog.e(TAG, "下载失败: ${e.message}", e)
            emitProgress(downloadUrl, 0L, -1L, false, e.message)
            return ToolResult.error("下载失败: ${e.message}")
        }
    }

    // ── MediaStore 写入 ──────────────────────────────────────────────────

    private fun downloadViaMediaStore(
        context: Context,
        downloadUrl: String,
        downloadKey: String,
        fileName: String,
        mimeType: String
    ): DownloadResult {
        val isImage = mimeType.startsWith("image/")
        val collectionUri = if (isImage) {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val displayNameColumn = if (isImage) MediaStore.Images.Media.DISPLAY_NAME else MediaStore.Video.Media.DISPLAY_NAME
        val mimeTypeColumn = if (isImage) MediaStore.Images.Media.MIME_TYPE else MediaStore.Video.Media.MIME_TYPE
        val relativePathColumn = if (isImage) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Video.Media.RELATIVE_PATH
        val isPendingColumn = if (isImage) MediaStore.Images.Media.IS_PENDING else MediaStore.Video.Media.IS_PENDING
        val mediaType = if (isImage) "image" else "video"
        val relativePath = if (isImage) IMAGE_RELATIVE_PATH else VIDEO_RELATIVE_PATH

        val deleted = deleteExistingMedia(context, fileName, isImage, relativePath)
        val resultStatus = if (deleted > 0) "overwritten" else "downloaded"
        if (deleted > 0) {
        }

        val values = ContentValues().apply {
            put(displayNameColumn, fileName)
            put(mimeTypeColumn, mimeType)
            put(relativePathColumn, relativePath)
            put(isPendingColumn, 1)
        }

        val uri = context.contentResolver
            .insert(collectionUri, values)
            ?: throw Exception("MediaStore insert 失败，无法创建${if (isImage) "图片" else "视频"}条目")


        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                downloadToStream(downloadUrl, output)
            } ?: throw Exception("无法打开 ContentResolver 输出流: $uri")

            values.clear()
            values.put(isPendingColumn, 0)
            context.contentResolver.update(uri, values, null, null)

            val filePath = buildFilePath(fileName, isImage)
            refreshMediaStore(context, filePath, mimeType)
            emitProgress(downloadUrl, -1L, -1L, true)

            return DownloadResult(status = resultStatus, filePath = filePath, folder = relativePath, mediaType = mediaType)
        } catch (e: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun deleteExistingMedia(context: Context, fileName: String, isImage: Boolean, relativePath: String): Int {
        val collectionUri = if (isImage) {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val displayNameColumn = if (isImage) MediaStore.Images.Media.DISPLAY_NAME else MediaStore.Video.Media.DISPLAY_NAME
        val relativePathColumn = if (isImage) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Video.Media.RELATIVE_PATH
        val selection = "$displayNameColumn=? AND $relativePathColumn=?"
        val args = arrayOf(fileName, "$relativePath/")
        return context.contentResolver.delete(collectionUri, selection, args)
    }

    /**
     * 将 HTTP 响应体数据流式写入 OutputStream，同时发射下载进度。
     * 失败时带进度上下文抛出。
     */
    private fun downloadToStream(downloadUrl: String, output: java.io.OutputStream) {
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.230 Mobile Safari/537.36")
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            response.close()
            throw Exception("HTTP ${response.code} ${response.message}")
        }

        val responseBody = response.body
            ?: throw Exception("HTTP 响应体为空")

        var inputStream: java.io.InputStream? = null
        try {
            inputStream = responseBody.byteStream()
            val contentLength = responseBody.contentLength()
            val totalBytes = if (contentLength > 0) contentLength else -1L
            val buffer = ByteArray(8192)
            var bytesRead: Int
            var totalRead = 0L
            var lastEmittedProgress = -1

            emitProgress(downloadUrl, 0L, totalBytes, false)

            while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                output.write(buffer, 0, bytesRead)
                totalRead += bytesRead

                if (totalBytes > 0) {
                    val progress = ((totalRead * 100) / totalBytes).toInt()
                    if (progress != lastEmittedProgress) {
                        lastEmittedProgress = progress
                        emitProgress(downloadUrl, totalRead, totalBytes, false)
                    }
                } else {
                    emitProgress(downloadUrl, totalRead, -1L, false)
                }
            }

        } finally {
            try { inputStream?.close() } catch (_: Exception) {}
            try { responseBody.close() } catch (_: Exception) {}
        }
    }

    // ── 辅助方法 ──────────────────────────────────────────────────────────

    private fun hashUrl(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    private fun buildFileName(url: String, downloadKey: String): String {
        val ext = extractExtension(url)
        return "castbot_${downloadKey}.$ext"
    }

    private fun extractExtension(url: String): String {
        val raw = url.substringAfterLast("/").substringBefore("?").substringBefore("#")
        val ext = raw.substringAfterLast(".", "").lowercase()
        return when (ext) {
            "mp4", "mov", "mkv", "avi", "webm", "3gp", "jpg", "jpeg", "png", "gif", "webp", "bmp" -> ext
            else -> "mp4"
        }
    }

    private fun inferMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast(".", "").lowercase()
        return when (ext) {
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            else -> "video/mp4"
        }
    }

    private fun buildFilePath(fileName: String, isImage: Boolean): String {
        val directory = if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES
        return "${Environment.getExternalStoragePublicDirectory(directory)}/CastBot/$fileName"
    }

    private fun refreshMediaStore(context: Context, filePath: String, mimeType: String) {
        try {
            MediaScannerConnection.scanFile(context, arrayOf(filePath), arrayOf(mimeType)) { path, uri ->
            }
        } catch (e: Exception) {
            XLog.w(TAG, "媒体扫描触发失败: ${e.message}")
        }
    }

    // ── 进度发射 ──────────────────────────────────────────────────────────

    private fun emitProgress(url: String, bytesRead: Long, totalBytes: Long, isFinished: Boolean, errorMsg: String? = null) {
        val progress = if (isFinished && errorMsg == null) {
            100
        } else if (totalBytes > 0) {
            ((bytesRead * 100) / totalBytes).toInt()
        } else {
            0
        }
        val event = DownloadProgressEvent(
            url = url,
            progress = progress,
            bytesDownloaded = bytesRead,
            totalBytes = totalBytes,
            isFinished = isFinished,
            errorMsg = errorMsg
        )
        try {
            runBlocking {
                ClawApplication.appViewModelInstance.emitDownloadProgress(event)
            }
        } catch (e: Exception) {
            XLog.w(TAG, "发射下载进度异常: ${e.message}")
        }
    }

    private data class DownloadResult(
        val status: String,
        val filePath: String,
        val folder: String,
        val mediaType: String
    )
}
