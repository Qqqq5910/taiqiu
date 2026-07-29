package com.apk.claw.android.apps.douyin.utils

import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.core.UniversalPageHandler
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.utils.PopupHandler
import com.apk.claw.android.utils.UiWaitUtils

/**
 * 抖音专用等待工具(带弹窗处理的等待工具)。
 *
 * 等待目标节点时，先等待一次；未出现再处理一次弹窗，并按相同等待时间再等待一次。
 * 最终只区分是否找到目标，以及未找到时是否处理过弹窗。
 */
object DouyinWaitUtils {

    private const val TAG = "DouyinWaitUtils"

    data class WaitNodeResult(
        val node: AccessibilityNodeInfo?,
        val popupHandled: Boolean,
    )

    /**
     * 等待抖音页面目标节点。
     *
     * 执行顺序：
     * 1. 先按 [timeoutMs] 等待一次，目标出现则直接返回节点。
     * 2. 未出现时处理一次弹窗。
     * 3. 再按 [timeoutMs] 等待一次，目标出现仍返回节点。
     * 4. 最终未出现时，node 为 null，popupHandled 表示这次等待过程中是否处理过弹窗。
     *
     * node 不为空时，调用方无需关心 popupHandled。
     */
    fun waitForFirstVisibleNodeWithPopupRecovery(
        service: ClawAccessibilityService,
        timeoutMs: Long = 3000L,
        desc: String,
        logTag: String = TAG,
        screenW: Int? = null,
        screenH: Int? = null,
        allowVlmFallback: Boolean = true,
        maxVlmSteps: Int = 1,
        query: () -> List<AccessibilityNodeInfo>,
    ): WaitNodeResult {
        val waitTime = timeoutMs.coerceAtLeast(0L)
        val firstNode = UiWaitUtils.waitForFirstVisibleNode(
            timeoutMs = waitTime,
            desc = "$desc-首次等待",
            screenW = screenW,
            screenH = screenH,
            query = query,
        )
        if (firstNode != null) return WaitNodeResult(node = firstNode, popupHandled = false)

        val popupHandled = handlePopupOnce(service, desc, logTag, allowVlmFallback, maxVlmSteps)

        val retryNode = UiWaitUtils.waitForFirstVisibleNode(
            timeoutMs = waitTime,
            desc = "$desc-弹窗处理后等待",
            screenW = screenW,
            screenH = screenH,
            query = query,
        )
        if (retryNode != null) return WaitNodeResult(node = retryNode, popupHandled = popupHandled)

        return WaitNodeResult(node = null, popupHandled = popupHandled)
    }

    fun dismissPopupsByVlm(
        logTag: String = TAG,
        logContext: String = "抖音弹窗VLM处理",
        maxSteps: Int = 3,
        service: ClawAccessibilityService? = ClawAccessibilityService.getInstance(),
    ): PopupHandler.Result {
        val activeService = service
            ?: return PopupHandler.Result(false, 0, PopupHandler.Method.NONE, "accessibility_unavailable", "无障碍服务未运行")
        return DouyinPopupHandler.handleByVlm(
            service = activeService,
            logTag = logTag,
            logContext = logContext,
            maxSteps = maxSteps,
        )
    }

    fun getNodes(service: ClawAccessibilityService): List<Map<String, Any>> {
        val result = UniversalPageHandler.extract(service, "auto")
        return (result["nodes"] as? List<*>)?.filterIsInstance<Map<String, Any>>() ?: emptyList()
    }

    private fun handlePopupOnce(
        service: ClawAccessibilityService,
        desc: String,
        logTag: String,
        allowVlmFallback: Boolean,
        maxVlmSteps: Int,
    ): Boolean {
        val nodes = getNodes(service)
        val result = DouyinPopupHandler.handle(
            service = service,
            nodes = nodes,
            logTag = logTag,
            logContext = "DouyinWaitUtils/等待目标节点/$desc",
            allowVlmFallback = allowVlmFallback,
            maxVlmSteps = maxVlmSteps,
        )
        if (result.handled) {
            Log.i(logTag, "[DouyinWaitUtils] 等待 '$desc' 未命中后已处理弹窗: ${result.message}")
        }
        return result.handled
    }
}
