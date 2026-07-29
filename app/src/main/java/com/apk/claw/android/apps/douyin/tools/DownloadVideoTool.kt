package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.ClawApplication
import com.apk.claw.android.floating.publish.PublishMediaMetadataResolver
import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.DownloadMediaTool
import com.apk.claw.android.tool.impl.FloatingOverlayTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * 抖音视频素材下载工具。
 *
 * 将指定 URL 的视频下载到设备 MediaStore，并等待系统媒体库扫描完成，
 * 确保抖音相册能立即读取到新文件。
 * 下载过程通过悬浮窗进度面板实时展示进度，失败时最多自动重试 2 次。
 * 成功返回 status="download_done"。
 */
class DownloadVideoTool : BaseTool() {

    companion object {
        private const val TAG = "DownloadVideoTool"
    }

    override fun getName() = "dy_download_video"
    override fun getDisplayName() = "抖音-下载素材"

    override fun getDescriptionEN() =
        "Downloads a video from a URL to the device MediaStore and waits for the media library to refresh, " +
            "so Douyin can immediately read the file from the album. " +
            "Shows a real-time download progress panel. Retries up to 2 times on failure. " +
            "Returns status='download_done' on success. " +
            "Required params: url, title, description. Optional params: hashtags, video_cover_url, duration_text, size_text, video_duration, video_size, poi_name."

    override fun getDescriptionCN() =
        "将指定 URL 的视频下载到设备媒体库，并等待系统扫描完成，确保抖音相册立即可见。" +
            "下载过程通过悬浮窗进度面板实时展示，失败时最多自动重试 2 次。" +
            "成功返回 status='download_done'。" +
            "必填参数：url、title、description；可选参数：hashtags、video_cover_url、duration_text、size_text、video_duration、video_size、poi_name。"

    override fun getParameters() = listOf(
        ToolParameter("url", "string", "视频或图片素材下载 URL", true),
        ToolParameter("title", "string", "作品标题", true),
        ToolParameter("description", "string", "作品描述正文，不包含 Hashtag", true),
        ToolParameter("hashtags", "string", "Hashtag 标签文本，可选，如 '#美食 #探店'", false),
        ToolParameter("video_cover_url", "string", "封面", false),
        ToolParameter("dispatch_deadline", "number", "任务派发确认截止时间，秒级 Unix timestamp；原样传入，不要转换为日期字符串", false),
        ToolParameter("keep_alive_days", "number", "作品需保持在线天数，例如 10", false),
        ToolParameter("duration_text", "string", "时长文案，优先于 video_duration", false),
        ToolParameter("size_text", "string", "大小文案，优先于 video_size", false),
        ToolParameter("video_duration", "number", "视频真实时长，单位秒；大于等于 10000 时按毫秒兼容", false),
        ToolParameter("video_size", "number", "视频真实大小，单位字节", false),
        ToolParameter("video_duration_seconds", "number", "视频真实时长，单位秒", false),
        ToolParameter("video_size_bytes", "number", "视频真实大小，单位字节", false),
        ToolParameter("poi_name", "string", "POI名称", false),
        ToolParameter("task_id", "string", "发布任务 ID，用于同一任务流内的一次性 UI 引导状态", false),
        ToolParameter("metadata_json", "string", "发布任务 UI 透传元数据，可包含 task_id", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult = runBlocking(Dispatchers.IO) {
        val overlayTool = FloatingOverlayTool()
        val url = requireString(params, "url")

        // 传递给 UI 的基础参数（用于悬浮窗卡片展示）
        val uiParams = mutableMapOf<String, Any>(
            "template" to "publish_task",
            "video_uri" to url
        )
        listOf(
            "title", "description", "hashtags", "hashtags_text", "video_cover_url",
            "dispatch_deadline", "keep_alive_days", "keep_alive_days_text",
            "duration_text", "size_text", "video_duration", "video_size",
            "video_duration_seconds", "video_size_bytes", "poi_name",
            "task_id", "metadata_json"
        ).forEach { key ->
            params[key]?.let { uiParams[key] = it }
        }
        PublishMediaMetadataResolver.fillMissingMetadata(uiParams, remoteUrl = url)
        val taskKey = PublishTaskUiPayloadStore.resolveTaskKey(
            explicitTaskId = uiParams["task_id"]?.toString(),
            metadataJson = uiParams["metadata_json"]?.toString(),
        )
        PublishTaskUiPayloadStore.merge(taskKey, uiParams)

        // 1. 下载前开启进度面板
        val downloadingParams = uiParams.toMutableMap()
        downloadingParams["action"] = "show_panel"
        downloadingParams["stage"] = "downloading_material"
        overlayTool.execute(downloadingParams)

        // 2. 并发监听下载进度刷新 UI，同时执行真实下载（最多重试 2 次）
        var progressJob: Job? = null
        try {
            var downloadRetryCount = 0
            val maxDownloadRetries = 2
            var downloadSuccess = false
            var downloadedFilePath: String? = null

            while (downloadRetryCount < maxDownloadRetries) {
                val appViewModel = ClawApplication.appViewModelInstance
                progressJob = launch {
                    appViewModel.downloadProgressFlow.collect { event ->
                        val progressParams = downloadingParams.toMutableMap()
                        progressParams["download_progress"] = event.progress / 100f
                        overlayTool.execute(progressParams)
                    }
                }

                val downloadDeferred = async(Dispatchers.IO) {
                    DownloadMediaTool().execute(mapOf("url" to url))
                }

                val downloadResult = downloadDeferred.await()
                progressJob?.cancel()
                progressJob = null

                if (downloadResult.isSuccess) {
                    downloadSuccess = true
                    downloadedFilePath = (downloadResult.data as? Map<*, *>)?.get("file_path")?.toString()
                    break
                }

                // 下载失败：弹出失败卡片，让用户选择重试或放弃
                val failedParams = uiParams.toMutableMap()
                failedParams["action"] = "request_choice"
                failedParams["stage"] = "download_failed"
                failedParams["confirm_value"] = "retry_download"
                val failedResult = overlayTool.execute(failedParams)

                val failedValue = (failedResult.data as? Map<*, *>)?.get("result")?.toString()
                if (failedValue != "retry_download") {
                    return@runBlocking ToolResult.success(mapOf(
                        "status" to "user_aborted",
                        "message" to "用户取消了重新下载"
                    ))
                }
                downloadRetryCount++
            }

            if (!downloadSuccess) {
                return@runBlocking ToolResult.success(mapOf(
                    "status" to "download_failed",
                    "message" to "下载素材重试已达上限($maxDownloadRetries 次)"
                ))
            }

            PublishMediaMetadataResolver.fillMissingMetadata(uiParams, remoteUrl = url, localFilePath = downloadedFilePath)
            PublishTaskUiPayloadStore.merge(taskKey, uiParams)

            // 3. 等待系统媒体库完成扫描，确保抖音相册能读取到新文件
            delay(5000L)

            val handoffParams = uiParams.toMutableMap()
            handoffParams["action"] = "show_panel"
            handoffParams["stage"] = "tiktok_handoff"
            handoffParams["auto_dismiss_ms"] = 2000L
            overlayTool.execute(handoffParams)
            delay(2000L)

            return@runBlocking ToolResult.success(mapOf(
                "status" to "download_done",
                "message" to "素材下载完成，媒体库已刷新"
            ))

        } finally {
            progressJob?.cancel()
        }
    }
}
