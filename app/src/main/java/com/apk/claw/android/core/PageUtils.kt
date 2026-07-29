package com.apk.claw.android.core

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

object PageUtils {
    /**
     * 从候选节点中选取与屏幕重叠面积最大（且 ≥ 50% 自身面积）的可见节点。
     */
    fun pickVisibleNode(
        nodes: List<AccessibilityNodeInfo>,
        screenW: Int,
        screenH: Int,
    ): AccessibilityNodeInfo? {
        val screen = Rect(0, 0, screenW, screenH)
        var best: AccessibilityNodeInfo? = null
        var bestOverlap = -1L
        for (node in nodes) {
            val b = Rect()
            node.getBoundsInScreen(b)
            val nodeArea = b.width().toLong() * b.height()
            if (nodeArea <= 0) continue
            val overlap = Rect(b)
            if (!overlap.intersect(screen)) continue
            val overlapArea = overlap.width().toLong() * overlap.height()
            if (overlapArea * 100 / nodeArea < 50) continue
            if (overlapArea > bestOverlap) {
                bestOverlap = overlapArea
                best = node
            }
        }
        return best
    }
}
