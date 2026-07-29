package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.floating.publish.PublishMediaMetadataResolver
import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.FloatingOverlayTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * 抖音草稿填写与发布确认工具。
 *
 * 前提：素材已通过 dy_download_video 下载到本地媒体库。
 * 本工具负责：
 *   1. 调用 DraftVideoTool 完成 11 步无障碍操作（打开抖音→选视频→填写内容→挂 POI）
 *   2. 弹出 publish_reminder 悬浮窗，阻塞等待用户手动在抖音点击发布并在悬浮窗确认
 *      支持 30 分钟超时，超时后提供重试入口
 *
 * 注意：本工具不会自动点击发布按钮，用户必须在抖音内手动操作。
 * 当因弹窗遮挡等可恢复错误失败时，可单独重试本工具，不会触发重复下载。
 */
class FillDraftAndConfirmPublishTool : BaseTool() {

    companion object {
        private const val TAG = "FillDraftConfirmPublish"
    }

    override fun getName() = "dy_fill_draft_and_confirm_publish"
    override fun getDisplayName() = "抖音-填写草稿并等待发布"

    override fun getDescriptionEN() =
        "Opens Douyin, selects the most recently downloaded video from the album, fills in title/description/hashtags, attaches POI, " +
            "then shows a floating reminder and blocks until the user MANUALLY taps Publish inside Douyin and confirms on the overlay. " +
            "This tool does NOT auto-click publish — the user must do that themselves. " +
            "Returns status='publish_done' after user confirmation. " +
            "Required params: url, title, description. Optional params: hashtags, video_cover_url, duration_text, size_text, video_duration, video_size, poi_name."

    override fun getDescriptionCN() =
        "打开抖音，从相册选取最新下载的视频，填写标题/描述/Hashtag 并挂载 POI。" +
            "完成后弹出待命悬浮窗，需用户【手动】在抖音内点击发布，再在悬浮窗上点击确认，工具才返回成功。" +
            "本工具不会自动点击发布按钒。成功返回 status='publish_done'。" +
            "必填参数：url、title、description；可选参数：hashtags、video_cover_url、duration_text、size_text、video_duration、video_size、poi_name。"

    override fun getParameters() = listOf(
        ToolParameter("url", "string", "视频或图片素材的原始下载 URL（用于悬浮窗卡片展示，不再用于下载）", true),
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
        val title = requireString(params, "title")
        val description = requireString(params, "description")
        val hashtags = optionalString(params, "hashtags", "")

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

        // 1. 打开抖音草稿预发布（11 步无障碍操作）
        val draftParams = mutableMapOf<String, Any>(
            "title" to title,
            "description" to description,
            "hashtags" to hashtags
        )
        params["poi_name"]?.let { draftParams["poi_name"] = it as String }

        val draftResult = DraftVideoTool().execute(draftParams)
        if (!draftResult.isSuccess) {
            return@runBlocking ToolResult.error(draftResult.error ?: "预发布遇到异常")
        }

        // 2. 弹出发布提醒，阻塞等待用户在抖音手动点击"发布"并在悬浮窗确认（最长 30 分钟）
        val reminderParams = uiParams.toMutableMap()
        reminderParams["action"] = "request_choice"
        reminderParams["stage"] = "publish_reminder"
        reminderParams["confirm_value"] = "publish_done"
        reminderParams["timeout_ms"] = PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS

        val reminderResult = overlayTool.execute(reminderParams)
        if (!reminderResult.isSuccess) {
            return@runBlocking ToolResult.error("等待用户确认发布时异常或超时: ${reminderResult.error}")
        }

        val reminderValue = (reminderResult.data as? Map<*, *>)?.get("result")?.toString()

        // 超时处理：提供重试入口，用户可选择重启检测或放弃
        if (reminderValue == "timeout") {
            val retryableAction = PublishTaskOverlayDecisionFlow.waitForRetryableFailureAction(
                overlayTool = overlayTool,
                uiParams = uiParams,
            )
            if (retryableAction != PublishTaskOverlayDecisionFlow.RetryableFailureAction.RESTART_VERIFICATION) {
                PublishTaskOverlayDecisionFlow.showTerminalFailure(overlayTool, uiParams)
                return@runBlocking PublishTaskOverlayDecisionFlow.verificationFailedResult(
                    "用户未在 30 分钟内确认发布，且未重启检测"
                )
            }
            return@runBlocking ToolResult.success(mapOf(
                "status" to "publish_done",
                "message" to "用户在发布超时提示后选择重启检测"
            ))
        }

        if (reminderValue != "publish_done") {
            return@runBlocking ToolResult.success(mapOf(
                "status" to "user_aborted",
                "message" to "用户取消了发布或未确认完成"
            ))
        }

        return@runBlocking ToolResult.success(mapOf(
            "status" to "publish_done",
            "message" to "用户已手动确认完成抖音视频发布"
        ))
    }
}
