package com.apk.claw.android.apps.douyin

import com.apk.claw.android.apps.douyin.tools.*
import com.apk.claw.android.core.AppPlugin
import com.apk.claw.android.core.PageDetector
import com.apk.claw.android.core.PageHandler
import com.apk.claw.android.tool.BaseTool

object DouyinPlugin : AppPlugin {
    override val appId: String = "com.ss.android.ugc.aweme"
    override val appName: String = "抖音"
    override val appPrompt: String = """
        [异常升级规则]
        - status 为 task_confirm_timeout、user_aborted、verification_failed、permission_failed_exhausted、download_failed 等非成功终态时，立即 finish。
        - 工具 error 中包含 "弹窗遮挡" 时：尝试使用 get_screen_info 并 tap 关闭弹窗，重试原工具。如果无法关闭或两次报错，直接 finish。
        - 其他 error 直接 finish 报告系统异常。
    """.trimIndent()

    override fun getTools(): List<BaseTool> = listOf(
        // BrowseFeedTool(),
        // CommentVideoTool(),
        // FollowAuthorTool(),
        // LikeVideoTool(),
        // FavoriteVideoTool(),
        // VisitAuthorTool(),
        // InteractLiveTool(),
        // FollowMicUsersTool(),
        // WaitForProgressTool(),
        // SearchTool(),
        // GetMyProfileTool(),
        // 以下原子 Tool 不注册为公开 LLM 工具，只作为编排 Tool 的内部步骤使用，
        // 避免模型绕过完整流程单独调用，影响下载->预发布、验证->取分享链接的原子性。
        // DraftVideoTool(),
        // GetCurrentVideoShareLinkTool(),
        // StartLiveTool(),
        // GetMicRequestsTool(),
        // AcceptMicRequestTool(),
        // GetLiveShareLinkTool(),
        // EnterLiveTool(),
        // NavigateToTool(),
        // DebugDrawGridTool(),
        // PromoteDramaTool(),
        // CheckPublishPreflightTool(),
        // DownloadAndDraftVideoTool(),
        // RequestPublishConfirmTool(),
        // NotifyPublishResultTool(),
    )

    override fun getPageDetector(): PageDetector = DouyinPageDetector

    override fun getPageHandlers(): Map<String, PageHandler> = emptyMap()
}
