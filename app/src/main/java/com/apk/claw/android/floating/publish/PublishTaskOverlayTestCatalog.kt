package com.apk.claw.android.floating.publish

data class PublishTaskOverlayTestItem(
    val id: String,
    val title: String,
    val stage: DouYinPublishTaskOverlayStage,
    val params: Map<String, Any>,
)

object PublishTaskOverlayTestCatalog {

    fun items(): List<PublishTaskOverlayTestItem> {
        return DouYinPublishTaskOverlayStage.entries.map { stage ->
            PublishTaskOverlayTestItem(
                id = stage.paramName,
                title = stage.displayTitle(),
                stage = stage,
                params = demoParamsFor(stage),
            )
        }
    }

    private fun demoParamsFor(stage: DouYinPublishTaskOverlayStage): Map<String, Any> {
        return buildMap {
            put("action", if (stage.requiresChoice()) "request_choice" else "show_panel")
            put("template", "publish_task")
            put("stage", stage.paramName)
            if (stage == DouYinPublishTaskOverlayStage.TASK_TRIGGERED) {
                put("bubble_badge_res", "task_triggered")
            }
            put("task_status_text", "待发布")
            put("countdown_text", "剩余 2 天 13 小时")
            put("video_uri", "https://static.voobee.ai/buzzdrama/2026/02/vids-fixed/8bffe81c662e4667b88c4de3bf162314/index.m3u8")
            put("duration_text", "00:36")
            put("size_text", "12M")
            put("title", "夏天的味道")
            put("description", "探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒")
            put("hashtags", "#火锅探店 #本地美食 #城市服务")
            put("poi_name", "川味火锅（万象城店）")
            if (stage == DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS) {
                remove("title")
            }
            if (stage == DouYinPublishTaskOverlayStage.PUBLISH_FAILED) {
                remove("hashtags")
            }
            put("keep_alive_days_text", "X")
            if (stage == DouYinPublishTaskOverlayStage.DOWNLOADING_MATERIAL) {
                put("download_progress", 0.3)
            }
            if (stage == DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED) {
                put("download_failed", true)
                put("confirm_value", "retry_download")
            }
            if (stage == DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE) {
                put("confirm_value", "restart_verification")
            }
            if (stage == DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF || stage == DouYinPublishTaskOverlayStage.VERIFYING) {
                put("auto_dismiss_ms", 2_000L)
            }
            if (stage.requiresChoice()) {
                put("timeout_ms", 30_000)
            }
        }
    }

    private fun DouYinPublishTaskOverlayStage.requiresChoice(): Boolean {
        return this in setOf(
            DouYinPublishTaskOverlayStage.TASK_TRIGGERED,
            DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED,
            DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            DouYinPublishTaskOverlayStage.VERIFICATION_READY,
            DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE,
            DouYinPublishTaskOverlayStage.PERMISSION_FAILED,
        )
    }

    private fun DouYinPublishTaskOverlayStage.displayTitle(): String {
        return when (this) {
            DouYinPublishTaskOverlayStage.SILENT_INTRO -> "空闲引导"
            DouYinPublishTaskOverlayStage.PERMISSION_CHECKING -> "权限检测中"
            DouYinPublishTaskOverlayStage.PERMISSION_FAILED -> "权限异常"
            DouYinPublishTaskOverlayStage.TASK_TRIGGERED -> "新任务提醒"
            DouYinPublishTaskOverlayStage.DOWNLOADING_MATERIAL -> "素材下载中"
            DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED -> "下载失败"
            DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF -> "抖音跳转"
            DouYinPublishTaskOverlayStage.PUBLISH_REMINDER -> "发布提醒"
            DouYinPublishTaskOverlayStage.VERIFICATION_READY -> "启动检测"
            DouYinPublishTaskOverlayStage.VERIFYING -> "检测中"
            DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE -> "检测失败（可重试）"
            DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS -> "发布成功"
            DouYinPublishTaskOverlayStage.PUBLISH_FAILED -> "发布失败"
        }
    }
}
