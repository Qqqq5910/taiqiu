package com.apk.claw.android.tool

import com.apk.claw.android.core.ClawAppManager
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.tool.impl.*
import com.apk.claw.android.tool.impl.mobile.*
import com.apk.claw.android.tool.impl.tv.*
import com.apk.claw.android.apps.douyin.tools.DownloadVideoTool
import com.apk.claw.android.apps.douyin.tools.FillDraftAndConfirmPublishTool
import com.apk.claw.android.apps.douyin.tools.RequestPublishConfirmTool
import com.apk.claw.android.apps.douyin.tools.PromoteDramaTool
import com.apk.claw.android.apps.douyin.tools.VerifyPublishResultTool
import com.apk.claw.android.apps.douyin.tools.CheckPublishPreflightTool
import com.apk.claw.android.apps.douyin.tools.NotifyPublishResultTool
import com.apk.claw.android.apps.game.tools.DetectPopupCloseTargetTool
import com.apk.claw.android.apps.game.tools.EnterDouyinMiniGameTool
import com.apk.claw.android.apps.game.tools.SuperBilliardsMasterTool
import com.apk.claw.android.core.DefaultHandler
import com.apk.claw.android.service.ClawAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ToolRegistry {

    enum class DeviceType { TV, MOBILE }

    /** 简单手势/按键工具：执行期间会直接触发 A11Y 事件，需在 execute 前开始观察。 */
    private val SIMPLE_TOOLS = setOf(
        "swipe", "tap", "long_press",
        "click_by_id", "click_by_text",
        "press_back", "press_home", "input_text", "press_enter"
    )

    private val commonTools = LinkedHashMap<String, BaseTool>()
    var deviceType: DeviceType = DeviceType.TV
        private set

    @JvmStatic
    fun getInstance(): ToolRegistry = this

    fun registerAllTools(type: DeviceType = DeviceType.TV) {
        deviceType = type
        commonTools.clear()
        registerCommonTools()
        when (type) {
            DeviceType.TV -> registerTvTools()
            DeviceType.MOBILE -> registerMobileTools()
        }
    }

    private fun registerCommonTools() {
        register(GetScreenInfoTool())
        register(FindNodeInfoTool())
        register(InputTextTool())
        register(PressBackTool())
        register(PressHomeTool())
        register(OpenAppTool())
        register(GetInstalledAppsTool())
        register(LockScreenTool())
        register(TakeScreenshotTool())
        register(WaitTool())
        register(PressEnterTool())
        register(RepeatActionsTool())
        register(FinishTool())
        register(GetCurrentPageTool())
        // floating_overlay 是内部 UI 能力，不能直接暴露给大模型；测试页请调用 FloatingOverlayInternalExecutor。
        // register(FloatingOverlayTool())
        // download_media 不注册为公开 LLM 工具，只作为抖音编排 Tool 的内部下载步骤使用，
        // 避免模型单独调用下载，绕过“下载->预发布”的完整业务流程。
        // register(DownloadMediaTool())
    }

    private fun registerTvTools() {
        register(VolumeUpTool())
        register(VolumeDownTool())
    }

    private fun registerMobileTools() {
        register(TapTool())
        register(LongPressTool())
        register(SwipeTool())
        register(ClickByTextTool())
        register(ClickByIdTool())
        // register(PromoteDramaTool())
        // register(CheckPublishPreflightTool())
        register(DownloadVideoTool())
        register(FillDraftAndConfirmPublishTool())
        register(RequestPublishConfirmTool())
        register(VerifyPublishResultTool())
        register(EnterDouyinMiniGameTool())
        register(SuperBilliardsMasterTool())
        register(DetectPopupCloseTargetTool())
        // register(AskUserTool())
        // register(NotifyPublishResultTool())
    }

    fun register(tool: BaseTool) {
        commonTools[tool.getName()] = tool
    }


    fun getTool(name: String): BaseTool? {
        // 1. 先查公共工具
        commonTools[name]?.let { return it }
        // 2. 再查 App 专属工具
        ClawAppManager.getEncounteredPlugins().forEach { plugin ->
            plugin.getTools().find { it.getName() == name }?.let { return it }
        }
        return null
    }

    fun getDisplayName(name: String): String = getTool(name)?.getDisplayName() ?: name

    fun getAllTools(): List<BaseTool> {
        val all = LinkedHashMap<String, BaseTool>()
        all.putAll(commonTools)
        ClawAppManager.getEncounteredPlugins().forEach { plugin ->
            plugin.getTools().forEach { tool ->
                all[tool.getName()] = tool
            }
        }
        return all.values.toList()
    }

    /**
     * 获取所有已注册工具（含未 encounter 的插件工具），供 Debug 面板使用。
     */
    fun getAllRegisteredTools(): List<BaseTool> {
        val all = LinkedHashMap<String, BaseTool>()
        all.putAll(commonTools)
        ClawAppManager.getRegisteredPlugins().forEach { plugin ->
            plugin.getTools().forEach { tool ->
                all[tool.getName()] = tool
            }
        }
        return all.values.toList()
    }

    fun executeTool(name: String, params: Map<String, Any>): ToolResult {
        val tool = getTool(name) ?: return ToolResult.error("Unknown tool: $name, available=${getAllTools().map { it.getName() }}")
        val callStart = System.currentTimeMillis()

        // 抖音专属工具名已带 dy_ 前缀
        val skipPageState = name == "finish" || name == "get_current_page" || name == "dy_search" || name == "dy_promote_drama" || name == "draft_video" || name == "notify_publish_result" || name == "floating_overlay"
            || name == "dy_download_video" || name == "dy_fill_draft_and_confirm_publish"
        val isSimple = name in SIMPLE_TOOLS
        val service = if (!skipPageState) ClawAccessibilityService.getInstance() else null

        val result = try {
            tool.execute(params)
        } catch (e: Exception) {
            ToolResult.error("Tool execution failed: ${e.message}")
        }

        // 自动追加执行后的语义页面状态快照（稳定等待由 UniversalPageHandler 内部处理）
        if (!skipPageState) {
            service?.let { svc ->
                val snapshot = ClawAppManager.getSnapshot(svc)
                result.appendPageState(snapshot)
            }
        }

        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        result.appendTimestamp(ts)
        CallTracer.recordTool(name, params.toMap(), callStart, result)

        return result
    }
}
