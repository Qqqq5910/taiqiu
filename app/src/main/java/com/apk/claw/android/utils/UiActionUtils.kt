package com.apk.claw.android.utils

import com.apk.claw.android.service.ClawAccessibilityService
import kotlin.random.Random

/**
 * UI 操作工具集。
 * 提供基于屏幕百分比的随机拟人点击能力。
 *
 * 节点查找与点击请使用 ClawAccessibilityService 的基础方法组合：
 *   service.findNodesByText(text)       → List<AccessibilityNodeInfo>
 *   PageUtils.pickVisibleNode(nodes)    → AccessibilityNodeInfo?
 *   service.clickNode(node)             → Boolean
 *   ClawAccessibilityService.recycleNodes(nodes)
 */
object UiActionUtils {

    private const val FALLBACK_SCREEN_W = 1080
    private const val FALLBACK_SCREEN_H = 2400

    private fun screenSize(service: ClawAccessibilityService): Pair<Int, Int> {
        val w = service.screenWidth.takeIf { it > 0 } ?: FALLBACK_SCREEN_W
        val h = service.screenHeight.takeIf { it > 0 } ?: FALLBACK_SCREEN_H
        return w to h
    }

    /**
     * 在屏幕百分比坐标范围内随机拟人点击。
     * 对标 U2 click_by_percent：随机坐标 + 拟人休眠收尾。
     */
    fun clickByPercent(
        service: ClawAccessibilityService,
        xMin: Float,
        xMax: Float,
        yMin: Float,
        yMax: Float
    ) {
        val (sw, sh) = screenSize(service)
        val x = Random.nextInt((sw * xMin).toInt(), (sw * xMax).toInt())
        val y = Random.nextInt((sh * yMin).toInt(), (sh * yMax).toInt())
        service.performTap(x, y)
        UiWaitUtils.humanSleep(0.7, 0.2)
    }
}
