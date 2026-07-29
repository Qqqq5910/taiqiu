package com.apk.claw.android.utils

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.service.ClawAccessibilityService
import kotlin.random.Random

/**
 * 对标 U2 wait_element / human_sleep 的智能等待工具。
 * 所有 Tool 均可调用，用于等待目标节点出现或拟人化休眠。
 *
 * 用法：
 *   UiWaitUtils.waitForNode(desc = "开直播", timeoutMs = 6000) { service.findNodesByText("开直播") }
 *   UiWaitUtils.humanSleep(0.7, 0.2) // 轻量操作
 *   UiWaitUtils.humanSleep(1.5, 0.3) // 中等操作
 */
object UiWaitUtils {

    private const val TAG = "UiWaitUtils"
    private const val POLL_INTERVAL_MS = 300L

    // ── 节点等待 ──────────────────────────────────────────────────────────

    /**
     * 轮询等待调用方提供的节点查询结果在当前窗口中可见。
     * 对标 U2 wait_element(device(...))。
     * 内置拟人延迟 humanSleep(0.7, 0.2)，无需额外调用。
     *
     * @param timeoutMs 超时毫秒数 [默认 5000ms]
     * @param desc      调试日志的可读描述
     * @param screenW   屏幕宽度；传入后启用屏幕 bounds 可见性筛选
     * @param screenH   屏幕高度；传入后启用屏幕 bounds 可见性筛选
     * @param query     每轮轮询时执行的节点查询函数，返回的节点会被自动回收
     * @return true=超时前找到可见节点；false=超时
     */
    fun waitForNode(
        timeoutMs: Long = 5000L,
        desc: String,
        screenW: Int? = null,
        screenH: Int? = null,
        query: () -> List<AccessibilityNodeInfo>,
    ): Boolean {
        humanSleep(0.7, 0.2)

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val nodes = query()
            try {
                if (firstVisibleNode(nodes, screenW, screenH) != null) {
                    val elapsed = timeoutMs - (deadline - System.currentTimeMillis())
                    Log.d(TAG, "waitForNode '$desc' 命中，耗时 ${elapsed}ms")
                    humanSleep(0.7, 0.2)  //找到后也固定等待一小段时间
                    return true
                }
            } catch (e: Exception) {
                Log.w(TAG, "waitForNode '$desc' 查询异常: ${e.message}")
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }

            try {
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                Log.w(TAG, "waitForNode '$desc' 被中断")
                return false
            }
        }

        Log.w(TAG, "waitForNode '$desc' 超时 (${timeoutMs}ms)")
        return false
    }

    /**
     * 轮询等待调用方提供的节点查询结果在当前窗口中出现可见节点，并返回第一个可见节点副本。
     * 调用方使用完返回节点后需要 recycle。
     *
     * 可见节点定义：节点 isVisibleToUser；如果传入 [screenW] / [screenH]，还要求节点 bounds 至少 50% 落在屏幕内。
     * 多个节点同时满足时，不按面积排序，直接返回查询结果中的第一个可见节点副本。
     *
     * @param timeoutMs 超时毫秒数 [默认 5000ms]
     * @param desc      调试日志的可读描述
     * @param screenW   屏幕宽度；传入后启用屏幕 bounds 可见性筛选
     * @param screenH   屏幕高度；传入后启用屏幕 bounds 可见性筛选
     * @param query     每轮轮询时执行的节点查询函数，返回的节点会被自动回收
     * @return 超时前第一个可见节点副本；超时返回 null
     */
    fun waitForFirstVisibleNode(
        timeoutMs: Long = 5000L,
        desc: String,
        screenW: Int? = null,
        screenH: Int? = null,
        query: () -> List<AccessibilityNodeInfo>,
    ): AccessibilityNodeInfo? {
        humanSleep(0.7, 0.2)

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val nodes = query()
            try {
                val node = firstVisibleNode(nodes, screenW, screenH)
                if (node != null) {
                    val elapsed = timeoutMs - (deadline - System.currentTimeMillis())
                    Log.d(TAG, "waitForFirstVisibleNode '$desc' 命中，耗时 ${elapsed}ms")
                    humanSleep(0.7, 0.2)
                    return AccessibilityNodeInfo.obtain(node)
                }
            } catch (e: Exception) {
                Log.w(TAG, "waitForFirstVisibleNode '$desc' 查询异常: ${e.message}")
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }

            try {
                Thread.sleep(POLL_INTERVAL_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                Log.w(TAG, "waitForFirstVisibleNode '$desc' 被中断")
                return null
            }
        }

        Log.w(TAG, "waitForFirstVisibleNode '$desc' 超时 (${timeoutMs}ms)")
        return null
    }

    private fun firstVisibleNode(
        nodes: List<AccessibilityNodeInfo>,
        screenW: Int? = null,
        screenH: Int? = null,
    ): AccessibilityNodeInfo? {
        return nodes.firstOrNull { node ->
            if (!node.isVisibleToUser) return@firstOrNull false
            if (screenW == null || screenH == null) return@firstOrNull true

            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val nodeArea = bounds.width().toLong() * bounds.height()
            if (nodeArea <= 0) return@firstOrNull false

            val overlap = Rect(bounds)
            if (!overlap.intersect(Rect(0, 0, screenW, screenH))) return@firstOrNull false
            val overlapArea = overlap.width().toLong() * overlap.height()
            overlapArea * 100 / nodeArea >= 50
        }
    }

    // ── 拟人化休眠 ────────────────────────────────────────────────────────

    /**
     * 拟人化休眠：均匀分布随机时长，避免固定 delay 被检测为脚本。
     *
     * @param base   中心值（秒）
     * @param spread 波动幅度（秒）
     */
    fun humanSleep(base: Double = 0.8, spread: Double = 0.3) {
        val t = maxOf(0.1, base + Random.nextDouble(-spread, spread))
        try { Thread.sleep((t * 1000).toLong()) } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
