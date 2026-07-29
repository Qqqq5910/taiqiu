package com.apk.claw.android.apps.douyin.tools

import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 等待视频播放进度到达指定百分比（wait_for_progress）。
 *
 * 通过读取进度条 SeekBar 的 text 属性（满量程 10000）计算当前播放百分比，
 * 轮询直到进度达到 target_progress。
 *
 * 参数语义：
 *   target_progress      : 针对长视频（≥30s，有进度条），等到播放达到该百分比后返回。
 *   short_video_wait_seconds : 针对短视频（<30s，无进度条），观看该时长后返回。
 *                          注意：实际等待 = short_video_wait_seconds - 检测阶段已消耗时间，
 *                          使函数总耗时贴近用户期望的观看时长。
 *   max_wait_seconds     : 硬性截止时间，不论走哪条路径，超时后强制返回。
 */
class WaitForProgressTool : BaseTool() {

    companion object {
        private const val TAG = "WaitForProgress"
        private const val SEEK_BAR_MAX = 10000f
        private const val POLL_INTERVAL_MS = 500L
        private const val DETECT_TIMEOUT_MS = 5000L  // 最多等 5s 确认有无进度条
        // 如果进度连续这么长时间都是 0，认为进度条数据不可靠，回退到 fallback 时间
        private const val ZERO_PROGRESS_TIMEOUT_MS = 5000L
    }

    override fun getName() = "dy_wait_for_progress"
    override fun getDisplayName() = "抖音-等待播放进度"

    override fun getDescriptionEN() =
        "Wait for the current video to reach a target playback percentage, or wait a fixed duration for short videos (<30s). " +
        "Parameters: " +
        "target_progress (0-100, required) — for long videos with a progress bar, wait until this percentage is reached; " +
        "short_video_wait_seconds (default 15) — for short videos without a progress bar, observe for this many seconds " +
        "(detection time is deducted so total elapsed ≈ this value); " +
        "max_wait_seconds (optional) — hard deadline: force-return regardless of the above two conditions."

    override fun getDescriptionCN() =
        "等待当前视频播放到指定进度，或对短视频固定观看一段时间后返回。\n" +
        "参数：\n" +
        "  target_progress (必填, 0~100)：针对长视频（≥30s，有进度条），等到播放进度达到该百分比。\n" +
        "  short_video_wait_seconds（默认 15）：针对短视频（<30s，无进度条），观看该时长后返回；\n" +
        "    实际睡眠 = short_video_wait_seconds - 检测阶段耗时，使函数总耗时贴近期望值。\n" +
        "  max_wait_seconds（可选）：硬性截止，不论走哪条路径，超时后立即返回。"

    override fun getParameters() = listOf(
        ToolParameter("target_progress", "number", "目标播放进度百分比，取值 0~100，针对长视频（默认 50）", false),
        ToolParameter("short_video_wait_seconds", "number", "短视频（无进度条）的观看时长，默认 15s；函数会自动扣除检测阶段耗时", false),
        ToolParameter("max_wait_seconds", "number", "硬性截止时间（秒），任何情况下超时强制返回（可选）", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val targetProgress = (params["target_progress"] as? Number)?.toFloat() ?: 50.0f
        val maxWaitSec = (params["max_wait_seconds"] as? Number)?.toLong()
        val shortVideoWaitSec = (params["short_video_wait_seconds"] as? Number)?.toLong()
            ?: (params["fallback_wait_seconds"] as? Number)?.toLong()  // 兼容旧参数名
            ?: 15L

        if (targetProgress < 0 || targetProgress > 100) {
            return ToolResult.error("target_progress 必须在 0~100 之间，当前值：$targetProgress")
        }

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val currentPageStr = DouyinPageDetector.detect(service)
        val type = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }
        val videoType = type.displayName

        Log.i(TAG, "开始等待进度达到 $targetProgress%，maxWait=${maxWaitSec}s, shortVideoWait=${shortVideoWaitSec}s")

        val taskStartMs = System.currentTimeMillis()

        // ── 阶段 1：检测是否存在进度条（最多 min(DETECT_TIMEOUT_MS, max_wait_seconds 剩余)）──
        val detectBudgetMs = if (maxWaitSec != null)
            minOf(DETECT_TIMEOUT_MS, maxWaitSec * 1000L)
        else
            DETECT_TIMEOUT_MS
        val detectEnd = System.currentTimeMillis() + detectBudgetMs
        var hasProgressBar: Boolean? = null
        while (System.currentTimeMillis() < detectEnd) {
            // 检查整体超时（max_wait_seconds）
            if (maxWaitSec != null && (System.currentTimeMillis() - taskStartMs) >= maxWaitSec * 1000L) {
                return ToolResult.success(mapOf(
                    "status"           to "max_wait_reached",
                    "reason"           to "max_wait_seconds exceeded during detection",
                    "current_progress" to 0.0f,
                    "video_type"       to videoType,
                    "elapsed_seconds"  to (System.currentTimeMillis() - taskStartMs) / 1000
                ))
            }

            val nodes = service.findNodesById(DouyinResIds.FEED_PROGRESS_BAR_ID)
            if (nodes.isNotEmpty()) {
                hasProgressBar = true
                ClawAccessibilityService.recycleNodes(nodes)
                break
            }
            ClawAccessibilityService.recycleNodes(nodes)
            Thread.sleep(POLL_INTERVAL_MS)
        }

        if (hasProgressBar == null) {
            // 检测超时，认为无进度条（短视频 <30s）
            val detectionElapsedMs = System.currentTimeMillis() - taskStartMs
            // 扣除检测阶段已消耗时间，使函数总耗时贴近 shortVideoWaitSec
            val targetSleepMs = shortVideoWaitSec * 1000L - detectionElapsedMs
            val maxRemainingMs = maxWaitSec?.let { it * 1000L - detectionElapsedMs } ?: Long.MAX_VALUE
            val actualSleepMs = minOf(targetSleepMs, maxRemainingMs).coerceAtLeast(0L)

            Log.i(TAG, "未检测到进度条，短视频，检测耗时 ${detectionElapsedMs}ms，还需睡 ${actualSleepMs}ms（目标总时长 ${shortVideoWaitSec}s）")
            if (actualSleepMs > 0) Thread.sleep(actualSleepMs)

            val totalElapsed = System.currentTimeMillis() - taskStartMs
            val hitMaxWait = maxWaitSec != null && totalElapsed >= maxWaitSec * 1000L
            return ToolResult.success(mapOf(
                "status"           to "fallback_wait",
                "reason"           to if (hitMaxWait) "max_wait_reached" else "no_progress_bar",
                "current_progress" to 0.0f,
                "video_type"       to videoType,
                "elapsed_seconds"  to totalElapsed / 1000,
            ))
        }

        // ── 阶段 2：轮询进度直到达到目标 ────────────────────────────────────────
        val startMs = System.currentTimeMillis()
        // 记录进度首次非零的时间，用于检测"进度一直为 0"的异常
        var firstNonZeroMs = -1L

        while (true) {
            val now = System.currentTimeMillis()
            val totalElapsed = now - taskStartMs
            val elapsed = now - startMs

            // 检查整体超时（max_wait_seconds）
            if (maxWaitSec != null && totalElapsed >= maxWaitSec * 1000L) {
                // 获取当前进度用于返回
                val currentPct = readCurrentProgress(service) ?: 0.0f
                return ToolResult.success(mapOf(
                    "status"           to "max_wait_reached",
                    "reason"           to "max_wait_seconds exceeded",
                    "current_progress" to "%.1f".format(currentPct).toFloat(),
                    "video_type"       to videoType,
                    "elapsed_seconds"  to totalElapsed / 1000
                ))
            }

            val nodes = service.findNodesById(DouyinResIds.FEED_PROGRESS_BAR_ID)
            val seekNode = nodes.firstOrNull()

            if (seekNode == null) {
                // 进度条消失（视频播放完毕或页面切换）
                ClawAccessibilityService.recycleNodes(nodes)
                Log.i(TAG, "进度条消失，视频可能已结束，耗时 ${elapsed}ms")
                return ToolResult.success(mapOf(
                    "status"           to "video_ended",
                    "reason"           to "progress bar disappeared",
                    "current_progress" to 100.0f,
                    "video_type"       to videoType,
                    "elapsed_seconds"  to totalElapsed / 1000,
                ))
            }

            // 优先 RangeInfo，再尝试 text 属性
            val currentVal: Float? = seekNode.rangeInfo?.current
                ?: seekNode.text?.toString()?.toFloatOrNull()
            val maxVal: Float = seekNode.rangeInfo?.max?.takeIf { it > 0 } ?: SEEK_BAR_MAX
            val hasRangeInfo = seekNode.rangeInfo != null
            ClawAccessibilityService.recycleNodes(nodes)

            if (currentVal != null) {
                val currentPct = currentVal / maxVal * 100f
                Log.i(TAG, "当前进度：${"%.1f".format(currentPct)}% (raw=$currentVal / max=$maxVal)，目标：$targetProgress%")

                if (currentPct > 0f && firstNonZeroMs < 0) {
                    firstNonZeroMs = now
                }

                // 进度达到目标，正常退出
                if (currentPct >= targetProgress) {
                    Log.i(TAG, "进度达到目标 $targetProgress%，耗时 ${elapsed}ms")
                    return ToolResult.success(mapOf(
                        "status"           to "reached",
                        "reason"           to "target progress reached",
                        "current_progress" to "%.1f".format(currentPct).toFloat(),
                        "target_progress"  to targetProgress,
                        "video_type"       to videoType,
                        "elapsed_seconds"  to totalElapsed / 1000,
                    ))
                }

                // 进度一直为 0 超过超时时间 → 进度数据不可靠，回退到 short_video_wait 剩余时间
                if (currentPct == 0f && elapsed >= ZERO_PROGRESS_TIMEOUT_MS) {
                    Log.i(TAG, "进度持续为 0 超过 ${ZERO_PROGRESS_TIMEOUT_MS / 1000}s，数据不可靠，改用短视频等待剩余时间")
                    val remainingShortWait = (shortVideoWaitSec * 1000L - totalElapsed).coerceAtLeast(0L)
                    val remainingMaxWait = maxWaitSec?.let { it * 1000L - totalElapsed }?.coerceAtLeast(0L) ?: Long.MAX_VALUE
                    val finalWait = minOf(remainingShortWait, remainingMaxWait)
                    if (finalWait > 0) Thread.sleep(finalWait)
                    val finalElapsed = System.currentTimeMillis() - taskStartMs
                    val hitMax = maxWaitSec != null && finalElapsed >= maxWaitSec * 1000L
                    return ToolResult.success(mapOf(
                        "status"           to "fallback_wait",
                        "reason"           to if (hitMax) "max_wait_reached" else "progress_stuck_at_zero",
                        "current_progress" to 0.0f,
                        "video_type"       to videoType,
                        "elapsed_seconds"  to finalElapsed / 1000,
                    ))
                }
            } else {
                Log.i(TAG, "进度值读取失败（hasRangeInfo=$hasRangeInfo），继续轮询...")
                if (elapsed >= ZERO_PROGRESS_TIMEOUT_MS) {
                    Log.i(TAG, "进度读取持续失败超过 ${ZERO_PROGRESS_TIMEOUT_MS / 1000}s，改用短视频等待剩余时间")
                    val remainingShortWait = (shortVideoWaitSec * 1000L - totalElapsed).coerceAtLeast(0L)
                    val remainingMaxWait = maxWaitSec?.let { it * 1000L - totalElapsed }?.coerceAtLeast(0L) ?: Long.MAX_VALUE
                    val finalWait = minOf(remainingShortWait, remainingMaxWait)
                    if (finalWait > 0) Thread.sleep(finalWait)
                    val finalElapsed = System.currentTimeMillis() - taskStartMs
                    val hitMax = maxWaitSec != null && finalElapsed >= maxWaitSec * 1000L
                    return ToolResult.success(mapOf(
                        "status"           to "fallback_wait",
                        "reason"           to if (hitMax) "max_wait_reached" else "progress_read_failed",
                        "current_progress" to 0.0f,
                        "video_type"       to videoType,
                        "elapsed_seconds"  to finalElapsed / 1000,
                    ))
                }
            }

            Thread.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun readCurrentProgress(service: ClawAccessibilityService): Float? {
        val nodes = service.findNodesById(DouyinResIds.FEED_PROGRESS_BAR_ID)
        val seekNode = nodes.firstOrNull() ?: return null
        return try {
            val currentVal = seekNode.rangeInfo?.current ?: seekNode.text?.toString()?.toFloatOrNull()
            val maxVal = seekNode.rangeInfo?.max?.takeIf { it > 0 } ?: SEEK_BAR_MAX
            if (currentVal != null) (currentVal / maxVal * 100f) else null
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }
}
