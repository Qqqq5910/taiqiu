package com.apk.claw.android.apps.douyin.tools

import android.content.Intent
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.floating.publish.PublishMediaMetadataResolver
import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.permission.PermissionPreflightChecker
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.FloatingOverlayTool
import com.apk.claw.android.ui.home.HomeActivity
import com.apk.claw.android.utils.XLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * 发布任务授权工具。
 * 1. 弹出任务卡片等待用户确认 (task_triggered)
 * 2. 检查权限
 * 3. 权限不足时跳转 HomeActivity 并在悬浮窗弹出提示 (permission_failed)
 * 4. 等待用户确认开通后重试，直到全部通过才返回
 */
class RequestPublishConfirmTool : BaseTool() {

    companion object {
        private const val TAG = "RequestPublishConfirm"
    }

    override fun getName() = "dy_request_publish_confirm"
    override fun getDisplayName() = "请求发布授权"

    override fun getDescriptionEN() =
        "Request publish authorization from the user. It shows the task_triggered floating overlay, waits for user confirmation, then checks required permissions. If permissions are missing, it directs the user to the settings page and blocks until granted. Required params: url, title, description. Optional params: hashtags, video_cover_url, duration_text, size_text, video_duration, video_size, poi_name."

    override fun getDescriptionCN() =
        "向用户请求发布授权。该工具会弹出任务触发悬浮窗，等待用户确认后自动检查系统和抖音环境权限。若权限不足，会引导用户前往设置页并阻塞等待，直至全部权限就绪才返回成功。此步骤在整个发布流程最开始调用。参数参考 floating_overlay publish_task 模板。"

    override fun getParameters() = listOf(
        ToolParameter("url", "string", "视频下载链接", true),
        ToolParameter("title", "string", "标题", true),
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

    override fun execute(params: Map<String, Any>): ToolResult {
        val overlayTool = FloatingOverlayTool()

        // 1. 发起任务确认 (task_triggered)
        val triggerParams = mutableMapOf<String, Any>(
            "action" to "request_choice",
            "template" to "publish_task",
            "stage" to "task_triggered",
            "bubble_badge_res" to "task_triggered",
            "timeout_ms" to PublishTaskOverlayDecisionFlow.DECISION_TIMEOUT_MS,
            "video_uri" to requireString(params, "url")
        )
        // 传递所有可选的 UI 参数
        listOf(
            "title", "description", "hashtags", "hashtags_text", "video_cover_url",
            "dispatch_deadline", "keep_alive_days", "keep_alive_days_text",
            "duration_text", "size_text", "video_duration", "video_size",
            "video_duration_seconds", "video_size_bytes", "poi_name",
            "task_id", "metadata_json"
        ).forEach { key ->
            params[key]?.let { triggerParams[key] = it }
        }
        PublishMediaMetadataResolver.fillMissingMetadata(triggerParams, remoteUrl = requireString(params, "url"))
        val taskKey = PublishTaskUiPayloadStore.resolveTaskKey(
            explicitTaskId = triggerParams["task_id"]?.toString(),
            metadataJson = triggerParams["metadata_json"]?.toString(),
        )
        PublishTaskUiPayloadStore.merge(taskKey, triggerParams)

        val triggerResult = overlayTool.execute(triggerParams)
        if (!triggerResult.isSuccess || triggerResult.data !is Map<*, *>) {
            return ToolResult.error("用户未确认任务或超时中止: ${triggerResult.error}")
        }
        val triggerValue = (triggerResult.data as Map<*, *>)["result"]?.toString()
        if (triggerValue == "timeout") {
            PublishTaskOverlayDecisionFlow.showIdleBubble(overlayTool)
            return ToolResult.success(mapOf(
                "status" to "task_confirm_timeout",
                "message" to "新任务 30 分钟内未确认，已回到空闲态"
            ))
        }
        if (triggerValue != "confirmed") {
            return ToolResult.error("用户拒绝了任务或操作异常")
        }

        // 2. 检查权限并处理卡点
        val context = ClawApplication.instance
        var retryCount = 0
        val maxRetries = 3

        while (retryCount < maxRetries) {
            val checkResult = PermissionPreflightChecker.check(context)
            if (checkResult.publishRequiredOk) {
                // 显示一瞬间的检测通过状态（或者不显示直接进入下载）
                return ToolResult.success(mapOf("status" to "confirmed_and_ready"))
            }

            // 权限不足，跳转到 HomeActivity 去开启
            XLog.w(TAG, "权限不足: $checkResult")
            val intent = Intent(context, HomeActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)

            // 弹出 permission_failed 让用户确认
            val failedParams = triggerParams.toMutableMap()
            failedParams["stage"] = "permission_failed"
            failedParams["confirm_value"] = "permission_granted"
            
            val failedResult = overlayTool.execute(failedParams)
            if (!failedResult.isSuccess) {
                return ToolResult.error("等待用户授权时异常或超时: ${failedResult.error}")
            }
            val failedValue = (failedResult.data as? Map<*, *>)?.get("result")?.toString()
            if (failedValue != "permission_granted") {
                return ToolResult.success(mapOf(
                    "status" to "user_aborted",
                    "message" to "用户未完成授权或中止操作"
                ))
            }
            
            // 用户点击了“我已开通”，循环回去再次检查
            retryCount++
        }

        return ToolResult.success(mapOf(
            "status" to "permission_failed_exhausted",
            "message" to "权限重试已达上限($maxRetries 次)，请手动检查手机设置后重新发起任务"
        ))
    }
}
