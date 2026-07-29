package com.apk.claw.android.tool.impl

import com.apk.claw.android.floating.FloatingOverlayInternalExecutor
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

class FloatingOverlayTool : BaseTool() {

    override fun getName() = "floating_overlay"
    override fun getDisplayName() = "悬浮窗展示"

    override fun getDescriptionEN() = """
        Display or update the persistent publish-task floating overlay UI powered by FloatingX.
        The floating bubble is persistent once overlay permission is available.
        Use action="show_bubble" only to ensure the persistent bubble is visible without showing a panel.
        Use action="dismiss" to hide the current panel while keeping the floating bubble visible.
        For action="show_panel" and action="request_choice", template="publish_task" and a valid stage are required. Generic panels are unsupported and rejected.
        Use bubble_badge_res to explicitly show a bubble badge by drawable resource name, for example task_triggered. If omitted, publish_task may derive the badge from its stage.
        For Douyin publish tasks, use template="publish_task" with a valid stage: silent_intro, task_triggered, downloading_material, download_failed, tiktok_handoff, publish_reminder, verification_ready, verifying, verification_failed_retryable, publish_success, publish_failed.
        When stage="tiktok_handoff", the UI shows the TikTok badge and auto-dismisses after 2 seconds by default; use this single stage after material download succeeds and before prompting the publish reminder.
        When stage="publish_reminder", use action="request_choice". The UI first points to Douyin's publish button, then reveals the "确认已完成发布" confirmation button after 10 seconds and returns value="publish_done" when tapped.
        When stage="verification_ready", use action="request_choice" and wait for value="start_verification" before starting verification.
        When stage="verifying", use action="show_panel". It shows the detecting panel and auto-dismisses after 2 seconds by default; do not use request_choice for this stage.
        When stage="verification_failed_retryable", use action="request_choice". The UI shows a failed task card and returns value="restart_verification" when the user taps restart verification.
        When stage="publish_failed", use action="show_panel". The UI shows the final failed task card without retry action.
        This tool only displays UI and returns user interaction results; it does not execute business actions.
    """.trimIndent()

    override fun getDescriptionCN() = """
        展示或更新基于 FloatingX 的发布任务悬浮窗 UI。
        悬浮球在悬浮窗权限可用后一律常驻。
        action="show_bubble"：仅确保常驻悬浮球显示，不显示弹窗面板。
        action="dismiss"：隐藏当前弹窗面板，悬浮球始终保留。
        action="show_panel" 和 action="request_choice" 必须传 template="publish_task" 和合法 stage；通用面板不再支持并会被拒绝。
        bubble_badge_res：可选，显式传入悬浮球右下角角标 drawable 资源名，例如 task_triggered；publish_task 下载中默认使用 material_downloading，下载失败默认使用 downloading_error，抖音跳转默认使用 bage_tiktok。
        抖音发布任务 UI 使用 template="publish_task"，并传入合法 stage：silent_intro、task_triggered、downloading_material、download_failed、tiktok_handoff、publish_reminder、verification_ready、verifying、verification_failed_retryable、publish_success、publish_failed。
        当 stage="tiktok_handoff" 时，UI 显示抖音角标并默认 2 秒自动消失；素材下载成功后到发布提醒前只使用这一个抖音跳转阶段。
        当 stage="publish_reminder" 时，应使用 action="request_choice"；UI 会先指向抖音发布按钮，10 秒后显示“确认已完成发布”按钮，点击后返回 value="publish_done"。
        当 stage="verification_ready" 时，应使用 action="request_choice"，等待用户点击“启动检测”并返回 value="start_verification" 后再开始检测。
        当 stage="verifying" 时，应使用 action="show_panel"；UI 展示检测中状态并默认 2 秒自动收起，不要对该阶段使用 request_choice。
        当 stage="verification_failed_retryable" 时，应使用 action="request_choice"；UI 展示任务不达标卡片和“重启检测”按钮，点击后返回 value="restart_verification"。
        当 stage="publish_failed" 时，应使用 action="show_panel"；UI 展示最终任务不达标卡片，不展示重试按钮。
        下载进度实时刷新：重复调用 action="show_panel" 或 request_choice，保持 overlay_id 不变，template="publish_task"，stage="downloading_material"，传入 download_progress（0.0-1.0）和可选 download_progress_text。
        本工具只负责展示 UI 和返回用户交互结果，不执行业务动作。
    """.trimIndent()

    override fun getParameters() = listOf(
        ToolParameter("action", "string", "show_bubble | show_panel | request_choice | dismiss", true),
        ToolParameter("bubble_badge_res", "string", "悬浮球右下角角标 drawable 资源名；仅主动传入时才显示，例如 task_triggered", false),
        ToolParameter("timeout_ms", "number", "request_choice 等待超时，默认 300000", false),
        ToolParameter("auto_dismiss_ms", "number", "show_panel 自动收起面板时长；publish_task stage=tiktok_handoff/verifying 默认 2000", false),
        ToolParameter("task_id", "string", "发布任务 ID；用于同一任务流内的一次性 UI 引导状态，优先于 metadata_json.task_id 和 overlay_id", false),
        ToolParameter("metadata_json", "string", "自定义透传 JSON 字符串，只随结果回传", false),
        ToolParameter("template", "string", "show_panel/request_choice 必须为 publish_task；dismiss/show_bubble 可不传", false),
        ToolParameter("stage", "string", "show_panel/request_choice 使用 publish_task 时必填：silent_intro | task_triggered | downloading_material | download_failed | tiktok_handoff | publish_reminder | verification_ready | verifying | verification_failed_retryable | publish_success | publish_failed", false),
        ToolParameter("task_status_text", "string", "publish_task 任务状态文案", false),
        ToolParameter("dispatch_deadline", "number", "publish_task 派发确认截止时间，秒级 Unix timestamp；原样传入，不要转换为日期字符串", false),
        ToolParameter("video_uri", "string", "publish_task 视频或图片素材 URI", false),
        ToolParameter("video_cover_url", "string", "publish_task 封面 URL", false),
        ToolParameter("duration_text", "string", "publish_task 素材时长文案，优先于 video_duration", false),
        ToolParameter("size_text", "string", "publish_task 素材大小文案，优先于 video_size", false),
        ToolParameter("video_duration", "number", "publish_task 素材真实时长，单位秒；大于等于 10000 时按毫秒兼容", false),
        ToolParameter("video_size", "number", "publish_task 素材真实大小，单位字节", false),
        ToolParameter("title", "string", "publish_task 作品标题", false),
        ToolParameter("description", "string", "publish_task 作品描述正文，不包含 Hashtag", false),
        ToolParameter("hashtags", "string", "publish_task Hashtag 标签文本", false),
        ToolParameter("poi_name", "string", "publish_task POI 名称", false),
        ToolParameter("keep_alive_days_text", "string", "publish_task 作品需保持在线天数", false),
        ToolParameter("keep_alive_days", "number", "publish_task 作品需保持在线天数，例如 10", false),
        ToolParameter("download_progress", "number", "publish_task 下载进度，0.0-1.0；stage=downloading_material 时用于实时进度条", false),
        ToolParameter("download_progress_text", "string", "publish_task 下载进度文案，例如 素材打包下载中(30%)；不传则根据 download_progress 自动生成", false),
        ToolParameter("download_failed", "boolean", "publish_task 下载失败标记；true 时悬浮球默认显示 downloading_error 角标", false),
        ToolParameter("confirm_value", "string", "publish_task 主操作返回值覆盖；verification_failed_retryable 默认 restart_verification", false),
    )

    override fun execute(params: Map<String, Any>): ToolResult = FloatingOverlayInternalExecutor.execute(params)
}
