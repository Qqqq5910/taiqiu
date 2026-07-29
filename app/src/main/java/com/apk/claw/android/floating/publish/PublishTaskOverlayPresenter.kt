package com.apk.claw.android.floating.publish

import com.apk.claw.android.R
import com.apk.claw.android.floating.model.FloatingOverlayButtonState
import com.apk.claw.android.floating.model.FloatingOverlayButtonStyle
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.model.FloatingOverlayStatus
import com.apk.claw.android.floating.model.FloatingOverlayUiState

object PublishTaskOverlayPresenter {

    private const val PANEL_WIDTH_DP = 387
    private const val ACTION_CONFIRM_PUBLISH = "confirmed"
    private const val ACTION_PUBLISH_DONE = "publish_done"
    private const val ACTION_PUBLISH_SUCCESS_ACKNOWLEDGED = "publish_success_acknowledged"
    private const val ACTION_START_VERIFICATION = "start_verification"
    private const val ACTION_RESTART_VERIFICATION = "restart_verification"
    private const val ACTION_RETRY_DOWNLOAD = "retry_download"

    fun present(
        overlayId: String,
        stage: DouYinPublishTaskOverlayStage,
        payload: PublishTaskOverlayPayload,
        confirmValue: String? = null,
        timeoutMs: Long = 300_000L,
        autoDismissMs: Long? = null,
        taskId: String? = null,
        metadataJson: String? = null,
    ): FloatingOverlayUiState {
        val panel = buildPanel(stage, payload, confirmValue)
        return FloatingOverlayUiState(
            overlayId = overlayId,
            title = panel.title,
            message = panel.message,
            status = statusFor(stage),
            bubbleVisible = true,
            panelVisible = true,
            bubbleBadge = bubbleBadgeFor(stage, payload),
            primaryButton = panel.primaryButton,
            secondaryButton = panel.secondaryButton,
            timeoutMs = timeoutMs,
            autoDismissMs = autoDismissMs,
            taskId = taskId,
            metadataJson = metadataJson,
            panelContent = FloatingOverlayPanelContent.PublishTask(
                overlayId = overlayId,
                stage = stage,
                badgeText = panel.badgeText,
                title = panel.title,
                message = panel.message,
                messageEmphasis = panel.messageEmphasis,
                showHeaderMeta = panel.showHeaderMeta,
                taskCard = panel.taskCard,
                processCard = panel.processCard,
                supportingText = panel.supportingText,
                trailingEmojiHint = panel.trailingEmojiHint,
                trailingHintImageRes = panel.trailingHintImageRes,
                trailingHintImageCount = panel.trailingHintImageCount,
                primaryActionInitiallyVisible = panel.primaryActionInitiallyVisible,
                primaryActionRevealDelayMs = panel.primaryActionRevealDelayMs,
                trailingEmojiInitiallyVisible = panel.trailingEmojiInitiallyVisible,
            ),
            preferredPanelWidthDp = panel.panelWidthDp,
            preferredPanelHeightDp = panel.preferredPanelHeightDp,
            bottomClearanceDp = panel.bottomClearanceDp,
        )
    }

    fun demoPayload(
        keepAliveDaysText: String = "X 天",
        videoCoverUrl: String? = null,
        downloadProgress: Float? = null,
        downloadFailed: Boolean = false,
    ): PublishTaskOverlayPayload {
        return PublishTaskOverlayPayload(
            taskStatusText = "待发布",
            countdownText = "剩余 2 天 13 小时",
            videoUri = "https://static.voobee.ai/buzzdrama/2026/02/vids-fixed/8bffe81c662e4667b88c4de3bf162314/index.m3u8",
            videoCoverRes = R.drawable.video_cover_placeholder,
            videoCoverUrl = videoCoverUrl,
            durationText = "00:36",
            sizeText = "12M",
            titleText = "夏天的味道",
            descriptionText = "探店打卡 | 这家火锅店也太香了！食材新鲜，环境超棒",
            hashtagsText = "#火锅探店 #本地美食 #城市服务",
            poiName = "川味火锅（万象城店）",
            keepAliveDaysText = keepAliveDaysText,
            downloadProgress = downloadProgress,
            downloadFailed = downloadFailed,
        )
    }

    private fun buildPanel(
        stage: DouYinPublishTaskOverlayStage,
        payload: PublishTaskOverlayPayload,
        confirmValue: String?,
    ): PanelDraft {
        return when (stage) {
            DouYinPublishTaskOverlayStage.SILENT_INTRO -> PanelDraft(
                badgeText = "Assistant",
                title = "Assistant",
                message = "嗨👋 我是你的任务助手。\n我会帮你关注新的任务机会。有适合你的任务时，会在这里提醒你。",
                preferredPanelHeightDp = 132,
                showHeaderMeta = false,
            )
            DouYinPublishTaskOverlayStage.PERMISSION_CHECKING -> processPanel(
                message = "正在检测系统权限和运行环境，请稍候...",
                preferredPanelHeightDp = 110,
                processIconRes = R.drawable.task_pending_check,
                processText = "权限检测中...",
                style = PublishTaskProcessCardStyle.VERIFYING,
            )
            DouYinPublishTaskOverlayStage.PERMISSION_FAILED -> processPanel(
                message = "部分系统权限未开启。请在设置页面中开通所需权限后，点击下方确认按钮。",
                preferredPanelHeightDp = 180,
                processIconRes = R.drawable.task_check_failed_icon,
                processText = "权限与环境异常",
                tone = PublishTaskCardTone.ERROR,
                primaryButton = FloatingOverlayButtonState(
                    text = "我已开通",
                    value = confirmValue ?: "permission_granted",
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
            )
            DouYinPublishTaskOverlayStage.TASK_TRIGGERED -> PanelDraft(
                badgeText = "待处理任务",
                title = "任务提醒",
                message = "你有一个新的待发布任务🔔\n点击下方确认发布按钮后，系统将自动开启发布流程。",
                preferredPanelHeightDp = 580,
                showHeaderMeta = false,
                taskCard = taskCard(
                    payload = payload,
                    statusText = payload.taskStatusText,
                    statusIconRes = R.drawable.task_detail_count_down,
                    countdownText = payload.countdownText,
                    tone = PublishTaskCardTone.NEUTRAL,
                    footerPrimaryAction = FloatingOverlayButtonState(
                        text = "确认发布",
                        value = confirmValue ?: ACTION_CONFIRM_PUBLISH,
                        style = FloatingOverlayButtonStyle.PRIMARY,
                    ),
                    footerSupportingText = "点击确认后，系统将自动完成视频下载→打开抖音APP→填充发布内容的全部流程",
                    footerSupportingTextEmphasis = "视频下载→打开抖音APP→填充发布内容",
                ),
            )
            DouYinPublishTaskOverlayStage.DOWNLOADING_MATERIAL -> processPanel(
                message = "正在为你准备发布素材，预计需要 2–3 分钟。下载完成后，我会自动进入后续发布流程，请稍等一下。",
                preferredPanelHeightDp = 136,
                processIconRes = R.drawable.task_material_downloding,
                processText = downloadProgressText(payload),
                progress = payload.downloadProgress,
            )
            DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED -> processPanel(
                message = "素材下载失败，请点击重新下载。",
                preferredPanelHeightDp = 180,
                processIconRes = R.drawable.download_failed,
                processText = "下载失败",
                tone = PublishTaskCardTone.ERROR,
                primaryButton = FloatingOverlayButtonState(
                    text = "重新下载",
                    value = confirmValue ?: ACTION_RETRY_DOWNLOAD,
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
            )
            DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF -> processPanel(
                message = "素材已下载完成，正在打开抖音，并自动填写内容，期间请勿操作手机。",
                preferredPanelHeightDp = 136,
                processIconRes = R.drawable.task_tiktok,
                processText = "打开抖音，内容填写中...",
                style = PublishTaskProcessCardStyle.TIKTOK_HANDOFF,
            )
            DouYinPublishTaskOverlayStage.PUBLISH_REMINDER -> PanelDraft(
                badgeText = "待发布",
                title = "发布提醒",
                message = "内容已填充完成。请点击抖音右下方「发作品」按钮完成发布。发布成功后，记得回来确认哦。",
                preferredPanelHeightDp = 214,
                bottomClearanceDp = 140,
                showHeaderMeta = false,
                processCard = PublishTaskProcessCardState(
                    iconRes = R.drawable.task_pending_post,
                    title = "任务待发布",
                ),
                primaryButton = FloatingOverlayButtonState(
                    text = "确认已完成发布",
                    value = confirmValue ?: ACTION_PUBLISH_DONE,
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
                trailingHintImageRes = R.drawable.publish_reminder_finger,
                trailingHintImageCount = 3,
                primaryActionInitiallyVisible = false,
                primaryActionRevealDelayMs = 10_000L,
                trailingEmojiInitiallyVisible = true,
            )
            DouYinPublishTaskOverlayStage.VERIFICATION_READY -> PanelDraft(
                badgeText = "等待检测",
                title = "启动检测",
                message = "请确认作品已发布至你的抖音主页。并在30分钟内尽快点击启动检测，超时未检测，或检测失败，任务将会判定为不达标。",
                preferredPanelHeightDp = 220,
                showHeaderMeta = false,
                processCard = PublishTaskProcessCardState(
                    iconRes = R.drawable.task_pending_check,
                    title = "任务待检测",
                ),
                primaryButton = FloatingOverlayButtonState(
                    text = "启动检测",
                    value = confirmValue ?: ACTION_START_VERIFICATION,
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
            )
            DouYinPublishTaskOverlayStage.VERIFYING -> processPanel(
                message = "正在打开你的抖音主页并检测作品，期间请勿操作手机。",
                preferredPanelHeightDp = 110,
                processIconRes = R.drawable.task_pending_check,
                processText = "任务检测中...",
                style = PublishTaskProcessCardStyle.VERIFYING,
            )
            DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE -> failedTaskPanel(
                payload = payload,
                message = "检测已超时或未通过检测，请重启检测。",
                preferredPanelHeightDp = 384,
                primaryButton = FloatingOverlayButtonState(
                    text = "重启检测",
                    value = confirmValue ?: ACTION_RESTART_VERIFICATION,
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
            )
            DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS -> PanelDraft(
                badgeText = "发布成功",
                title = "任务发布成功",
                message = "已检测到作品。请保持该作品在线 ${payload.keepAliveDaysDisplayText()}，满足要求后任务才会达标。",
                messageEmphasis = "请保持该作品在线 ${payload.keepAliveDaysDisplayText()}",
                primaryButton = FloatingOverlayButtonState(
                    text = "我知道了",
                    value = confirmValue ?: ACTION_PUBLISH_SUCCESS_ACKNOWLEDGED,
                    style = FloatingOverlayButtonStyle.PRIMARY,
                ),
                preferredPanelHeightDp = 402,
                showHeaderMeta = false,
                taskCard = taskCard(
                    payload = payload,
                    statusText = "任务发布成功",
                    statusIconRes = R.drawable.task_done,
                    countdownText = null,
                    tone = PublishTaskCardTone.SUCCESS,
                ),
            )
            DouYinPublishTaskOverlayStage.PUBLISH_FAILED -> failedTaskPanel(
                payload = payload,
                message = "暂未检测到相关作品，当前任务不达标。",
                preferredPanelHeightDp = 322,
                primaryButton = null,
            )
        }
    }

    private fun failedTaskPanel(
        payload: PublishTaskOverlayPayload,
        message: String,
        preferredPanelHeightDp: Int,
        primaryButton: FloatingOverlayButtonState?,
    ): PanelDraft {
        return PanelDraft(
            badgeText = "任务不达标",
            title = "任务不达标",
            message = message,
            preferredPanelHeightDp = preferredPanelHeightDp,
            showHeaderMeta = false,
            primaryButton = primaryButton,
            taskCard = taskCard(
                payload = payload,
                statusText = "任务不达标",
                statusIconRes = R.drawable.task_check_failed_icon,
                countdownText = null,
                tone = PublishTaskCardTone.ERROR,
            ),
        )
    }

    private fun processPanel(
        message: String,
        preferredPanelHeightDp: Int,
        processIconRes: Int,
        processText: String,
        tone: PublishTaskCardTone = PublishTaskCardTone.NEUTRAL,
        progress: Float? = null,
        primaryButton: FloatingOverlayButtonState? = null,
        style: PublishTaskProcessCardStyle = PublishTaskProcessCardStyle.DEFAULT,
    ): PanelDraft {
        return PanelDraft(
            badgeText = processText,
            title = processText,
            message = message,
            preferredPanelHeightDp = preferredPanelHeightDp,
            showHeaderMeta = false,
            primaryButton = primaryButton,
            processCard = PublishTaskProcessCardState(
                iconRes = processIconRes,
                title = processText,
                tone = tone,
                progress = progress,
                style = style,
            ),
        )
    }

    private fun bubbleBadgeFor(
        stage: DouYinPublishTaskOverlayStage,
        payload: PublishTaskOverlayPayload,
    ): com.apk.claw.android.floating.model.FloatingOverlayBubbleBadge? {
        val iconRes = when {
            payload.downloadFailed || stage == DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED -> R.drawable.downloading_error
            stage == DouYinPublishTaskOverlayStage.PERMISSION_CHECKING -> R.drawable.badge_task_checking
            stage == DouYinPublishTaskOverlayStage.PERMISSION_FAILED -> R.drawable.badge_task_failed
            stage == DouYinPublishTaskOverlayStage.DOWNLOADING_MATERIAL -> R.drawable.material_downloading
            stage == DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF -> R.drawable.bage_tiktok
            stage == DouYinPublishTaskOverlayStage.VERIFICATION_READY -> R.drawable.badge_task_ready_to_check
            stage == DouYinPublishTaskOverlayStage.VERIFYING -> R.drawable.badge_task_checking
            stage == DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE -> R.drawable.badge_task_failed
            stage == DouYinPublishTaskOverlayStage.PUBLISH_FAILED -> R.drawable.badge_task_failed
            else -> return null
        }
        return com.apk.claw.android.floating.model.FloatingOverlayBubbleBadge(iconRes = iconRes)
    }

    private fun downloadProgressText(payload: PublishTaskOverlayPayload): String {
        payload.downloadProgressText?.takeIf { it.isNotBlank() }?.let { return it }
        val progress = payload.downloadProgress ?: return "素材下载中"
        val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
        return "素材打包下载中($percent%)"
    }

    private fun PublishTaskOverlayPayload.keepAliveDaysDisplayText(): String {
        return normalizedKeepAliveDaysText(keepAliveDaysText)
    }

    private fun taskCard(
        payload: PublishTaskOverlayPayload,
        statusText: String,
        statusIconRes: Int,
        countdownText: String?,
        tone: PublishTaskCardTone,
        footerPrimaryAction: FloatingOverlayButtonState? = null,
        footerSupportingText: String? = null,
        footerSupportingTextEmphasis: String? = null,
    ): PublishTaskCardState {
        return PublishTaskCardState(
            statusText = statusText,
            statusIconRes = statusIconRes,
            countdownText = countdownText,
            tone = tone,
            mediaPreview = PublishTaskMediaPreviewState(
                coverRes = payload.videoCoverRes ?: R.drawable.video_cover_placeholder,
                coverUrl = payload.videoCoverUrl,
                videoUri = payload.videoUri,
                durationText = payload.durationText,
                sizeText = payload.sizeText,
                showPlayButton = true,
            ),
            titleRow = metadataRowOrNull(
                iconRes = R.drawable.task_detail_title,
                label = "标题",
                value = payload.titleText,
            ),
            descriptionRow = metadataRowOrNull(
                iconRes = R.drawable.task_promotion,
                label = "作品描述",
                value = payload.descriptionText,
            ),
            hashtagsRow = metadataRowOrNull(
                iconRes = R.drawable.task_hastag,
                label = "话题词",
                value = payload.hashtagsText,
            ),
            poiRow = metadataRowOrNull(
                iconRes = R.drawable.task_location,
                label = "挂载POI",
                value = payload.poiName,
                supportingText = payload.poiAddress,
            ),
            footerPrimaryAction = footerPrimaryAction,
            footerSupportingText = footerSupportingText,
            footerSupportingTextEmphasis = footerSupportingTextEmphasis,
        )
    }

    private fun metadataRowOrNull(
        iconRes: Int,
        label: String,
        value: String,
        supportingText: String? = null,
    ): PublishTaskMetadataRowState? {
        val normalizedValue = value.takeIf { it.isNotBlank() }
        val normalizedSupportingText = supportingText?.takeIf { it.isNotBlank() }
        if (normalizedValue == null && normalizedSupportingText == null) return null
        return PublishTaskMetadataRowState(
            iconRes = iconRes,
            label = label,
            value = normalizedValue.orEmpty(),
            supportingText = normalizedSupportingText,
        )
    }

    private fun normalizedKeepAliveDaysText(rawText: String): String {
        val text = rawText.trim().ifBlank { "X 天" }
        val dayUnitMatch = Regex("^(.+?)\\s*天$").matchEntire(text)
        return when {
            dayUnitMatch != null -> "${dayUnitMatch.groupValues[1].trim()} 天"
            text.all { it.isDigit() } || text.equals("X", ignoreCase = true) -> "$text 天"
            else -> text
        }
    }

    private fun statusFor(stage: DouYinPublishTaskOverlayStage): FloatingOverlayStatus {
        return when (stage) {
            DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS -> FloatingOverlayStatus.SUCCESS
            DouYinPublishTaskOverlayStage.PUBLISH_FAILED,
            DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE,
            DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED -> FloatingOverlayStatus.ERROR
            DouYinPublishTaskOverlayStage.TASK_TRIGGERED,
            DouYinPublishTaskOverlayStage.PUBLISH_REMINDER,
            DouYinPublishTaskOverlayStage.VERIFICATION_READY,
            DouYinPublishTaskOverlayStage.PERMISSION_FAILED,
            DouYinPublishTaskOverlayStage.SILENT_INTRO -> FloatingOverlayStatus.INFO
            else -> FloatingOverlayStatus.RUNNING
        }
    }

    private data class PanelDraft(
        val badgeText: String,
        val title: String,
        val message: String,
        val messageEmphasis: String? = null,
        val primaryButton: FloatingOverlayButtonState? = null,
        val secondaryButton: FloatingOverlayButtonState? = null,
        val panelWidthDp: Int = PANEL_WIDTH_DP,
        val preferredPanelHeightDp: Int,
        val bottomClearanceDp: Int? = null,
        val showHeaderMeta: Boolean = true,
        val taskCard: PublishTaskCardState? = null,
        val processCard: PublishTaskProcessCardState? = null,
        val supportingText: String? = null,
        val trailingEmojiHint: String? = null,
        val trailingHintImageRes: Int? = null,
        val trailingHintImageCount: Int = 0,
        val primaryActionInitiallyVisible: Boolean = true,
        val primaryActionRevealDelayMs: Long? = null,
        val trailingEmojiInitiallyVisible: Boolean = true,
    )
}
