package com.apk.claw.android.apps.douyin.utils

import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.utils.PopupHandler

/**
 * 抖音弹窗处理规则封装。
 *
 * 新增能通过无障碍节点确定的弹窗时，优先追加 [ACCESSIBILITY_RULES]；
 * 仅节点不稳定或需要视觉判断时，再追加 [VLM_PROMPT_RULES]。
 */
object DouyinPopupHandler {

    private const val TAG = "DouyinPopupHandler"

    private val ACCESSIBILITY_RULES = listOf(
        PopupHandler.AccessibilityRule(
            name = "继续编辑作品弹窗",
            triggerKeywords = listOf("存草稿", "去编辑"),
            targetKeywords = listOf("取消", "关闭"),
        ),
    )

    private val VLM_PROMPT_RULES = listOf(
        "手机系统位置服务开关弹窗：如果看到的是系统级位置服务开关/系统设置引导，尤其按钮为‘暂不开启’和‘去开启’，点击‘暂不开启’；不要点击‘去开启’。这条只适用于系统设置开关弹窗，不适用于抖音内的‘访问地理位置信息权限说明’。",
        "抖音位置权限说明弹窗：如果看到标题类似‘访问地理位置信息权限说明’，正文说明‘用于帮助你在发布的视频/图文/直播等内容中展示位置’，底部按钮为‘取消’和‘立即开启’，点击右侧‘立即开启’按钮中心；不要点击左侧‘取消’，也不要点击右上角 X。",
        "地点/定位权限、抖音自身权限类弹窗：如果不是系统位置服务开关，而是应用权限授权，点击肯定答复，例如‘立即开启’、‘开启定位’、‘允许’、‘仅在使用中允许’、‘始终允许’、‘确定’；不要点‘拒绝’、‘取消’或 X。",
        "更新/升级类弹窗：点击‘不更新’、‘暂不更新’、‘以后再说’、‘取消’或 X/×/关闭；不要点击‘立即更新’。",
        "青少年模式/青少年守护类弹窗：点击‘不开启’、‘暂不开启’、‘暂不设置’、‘不再提醒’或 X/×/关闭；不要进入设置或开启流程。",
        "协议/条款/隐私类弹窗：点击‘我知道了’、‘同意’、‘同意并继续’、‘已阅读并同意’、‘确定’等肯定答复。",
        "草稿续编类弹窗：如果弹窗文案类似‘继续编辑作品吗？’并提供‘存草稿’‘去编辑’，不要点击‘存草稿’或‘去编辑’，点击弹窗右上角 X/× 关闭，回到正常首页流程。",
        "广告/活动类弹窗：优先点击真正的 X/×/关闭图标中心；如果没有 X，再点击‘跳过’。",
        "如果有‘今日不再弹出/不再提示/不再显示’等复选框且未勾选，可以优先点击复选框中心。",
    )

    fun handleByAccessibilityRules(
        service: ClawAccessibilityService,
        nodes: List<Map<String, Any>>,
        logTag: String = TAG,
        logContext: String = "抖音弹窗无障碍规则",
    ): PopupHandler.Result {
        return PopupHandler.handleByAccessibilityRules(
            service = service,
            nodes = nodes,
            rules = ACCESSIBILITY_RULES,
            logTag = logTag,
            logContext = logContext,
        )
    }

    fun handleByVlm(
        service: ClawAccessibilityService,
        logTag: String = TAG,
        logContext: String = "抖音弹窗VLM处理",
        maxSteps: Int = 3,
    ): PopupHandler.Result {
        return PopupHandler.handleByVlm(
            service = service,
            promptRules = VLM_PROMPT_RULES,
            logTag = logTag,
            logContext = logContext,
            maxSteps = maxSteps,
        )
    }

    fun handle(
        service: ClawAccessibilityService,
        nodes: List<Map<String, Any>>,
        logTag: String = TAG,
        logContext: String = "抖音弹窗处理",
        allowVlmFallback: Boolean = true,
        maxVlmSteps: Int = 3,
    ): PopupHandler.Result {
        val byNode = handleByAccessibilityRules(service, nodes, logTag, logContext)
        if (byNode.handled || !allowVlmFallback) return byNode
        return handleByVlm(service, logTag, logContext, maxVlmSteps)
    }
}
