package com.apk.claw.android.apps.douyin.utils

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.tools.NavigateToTool
import com.apk.claw.android.core.MatchMode
import com.apk.claw.android.core.PageUtils
import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 抖音搜索页公共无障碍操作。
 *
 * 这里集中放“进入搜索、输入关键词、提交搜索”这类 AccessibilityService 能稳定拿到的导航动作。
 * H5/Canvas 内部按钮如果节点不可见，再交给截图/VLM 处理。
 */
object DouyinSearchUtils {
    private const val TAG = "DouyinSearchUtils"
    private const val WAIT_AFTER_NAVIGATE_MS = 1500L
    private const val WAIT_AFTER_OPEN_SEARCH_MS = 1000L
    private const val WAIT_AFTER_INPUT_MS = 500L
    private const val WAIT_AFTER_SUBMIT_MS = 1800L

    data class SearchFlowResult(
        val success: Boolean,
        val message: String,
        val steps: List<Map<String, Any?>>,
    )

    fun searchFromFeed(
        service: ClawAccessibilityService,
        query: String,
        ensureFeed: Boolean = true,
        waitAfterSubmitMs: Long = WAIT_AFTER_SUBMIT_MS,
    ): SearchFlowResult {
        val steps = mutableListOf<Map<String, Any?>>()
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        if (ensureFeed) {
            val navResult = NavigateToTool().execute(mapOf("target" to "feed"))
            steps.add(step("feed", navResult.isSuccess, if (navResult.isSuccess) "已进入推荐流" else "进入推荐流失败: ${navResult.error}"))
            if (!navResult.isSuccess) {
                return SearchFlowResult(false, "无法回到抖音推荐流", steps)
            }
            Thread.sleep(WAIT_AFTER_NAVIGATE_MS)
        }

        if (!clickSearchEntry(service, screenW, screenH)) {
            steps.add(step("open_search", false, "未找到或无法点击搜索入口"))
            return SearchFlowResult(false, "未找到或无法点击搜索入口", steps)
        }
        steps.add(step("open_search", true, "已打开搜索页"))
        Thread.sleep(WAIT_AFTER_OPEN_SEARCH_MS)

        if (!inputQuery(service, query, screenW, screenH)) {
            steps.add(step("input_query", false, "无法输入搜索词"))
            return SearchFlowResult(false, "无法输入搜索词：$query", steps)
        }
        steps.add(step("input_query", true, "已输入搜索词：$query"))
        Thread.sleep(WAIT_AFTER_INPUT_MS)

        if (!clickDoSearch(service, screenW, screenH)) {
            steps.add(step("submit_search", false, "无法点击搜索按钮"))
            return SearchFlowResult(false, "无法提交搜索：$query", steps)
        }
        steps.add(step("submit_search", true, "已提交搜索"))
        Thread.sleep(waitAfterSubmitMs)

        return SearchFlowResult(true, "已完成抖音搜索：$query", steps)
    }

    fun clickSearchEntry(service: ClawAccessibilityService): Boolean {
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        return clickSearchEntry(service, screenW, screenH)
    }

    fun clickSearchEntry(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        val idNodes = service.findNodesById(DouyinResIds.SEARCH_ENTRY_ID)
        try {
            val entry = PageUtils.pickVisibleNode(idNodes, screenW, screenH)
            if (entry != null) {
                val bounds = Rect()
                entry.getBoundsInScreen(bounds)
                val ok = service.performTap(bounds.centerX(), bounds.centerY())
                Log.i(TAG, "通过 ID 点击搜索入口: $bounds ok=$ok")
                return ok
            }
        } finally {
            ClawAccessibilityService.recycleNodes(idNodes)
        }

        val descNodes = service.findNodesByContentDescription("搜索", MatchMode.EXACT)
        try {
            val entry = descNodes.firstTopVisible(screenW, screenH)
            if (entry != null) {
                val ok = service.humanClickNode(entry)
                Log.i(TAG, "通过 content-desc 点击搜索入口 ok=$ok")
                return ok
            }
        } finally {
            ClawAccessibilityService.recycleNodes(descNodes)
        }

        val textNodes = service.findNodesByText("搜索")
        try {
            val entry = textNodes.firstTopVisible(screenW, screenH)
            if (entry != null) {
                val ok = service.humanClickNode(entry)
                Log.i(TAG, "通过 text 点击搜索入口 ok=$ok")
                return ok
            }
        } finally {
            ClawAccessibilityService.recycleNodes(textNodes)
        }

        return false
    }

    fun inputQuery(service: ClawAccessibilityService, query: String): Boolean {
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        return inputQuery(service, query, screenW, screenH)
    }

    fun inputQuery(service: ClawAccessibilityService, query: String, screenW: Int, screenH: Int): Boolean {
        repeat(8) {
            val idNodes = service.findNodesById(DouyinResIds.SEARCH_INPUT_ID)
            try {
                val input = PageUtils.pickVisibleNode(idNodes, screenW, screenH)
                if (input != null) {
                    val ok = service.setNodeText(input, query)
                    Log.i(TAG, "通过搜索框 ID 输入关键词 ok=$ok")
                    return ok
                }
            } finally {
                ClawAccessibilityService.recycleNodes(idNodes)
            }

            val hintNodes = service.findEditTextByHint("搜索", MatchMode.CONTAINS)
            try {
                val input = PageUtils.pickVisibleNode(hintNodes, screenW, screenH)
                if (input != null) {
                    val ok = service.setNodeText(input, query)
                    Log.i(TAG, "通过搜索框 hint 输入关键词 ok=$ok")
                    return ok
                }
            } finally {
                ClawAccessibilityService.recycleNodes(hintNodes)
            }

            Thread.sleep(400L)
        }
        return false
    }

    fun clickDoSearch(service: ClawAccessibilityService): Boolean {
        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        return clickDoSearch(service, screenW, screenH)
    }

    fun clickDoSearch(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        val nodes = service.findNodesByText("搜索")
        try {
            val button = nodes.firstOrNull { node ->
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                bounds.width() > 0 &&
                    bounds.height() > 0 &&
                    bounds.top < screenH * 0.3 &&
                    bounds.centerX() > screenW * 0.65
            }
            if (button != null) {
                val bounds = Rect()
                button.getBoundsInScreen(bounds)
                val ok = service.performTap(bounds.centerX(), bounds.centerY())
                Log.i(TAG, "点击搜索执行按钮: $bounds ok=$ok")
                return ok
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }

        Log.i(TAG, "未找到搜索执行按钮，发送 ENTER")
        return service.sendKeyEvent(66)
    }

    private fun List<AccessibilityNodeInfo>.firstTopVisible(screenW: Int, screenH: Int): AccessibilityNodeInfo? {
        return firstOrNull { node ->
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            bounds.width() > 0 &&
                bounds.height() > 0 &&
                bounds.top < screenH * 0.25 &&
                bounds.left < screenW &&
                bounds.right > 0
        } ?: PageUtils.pickVisibleNode(this, screenW, screenH)
    }

    private fun step(name: String, success: Boolean, message: String): Map<String, Any?> = mapOf(
        "name" to name,
        "success" to success,
        "message" to message,
    )
}
