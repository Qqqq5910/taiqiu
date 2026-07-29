package com.apk.claw.android.utils

import android.util.Log

/**
 * 性能埋点统计工具。
 *
 * ADB 过滤命令（只看性能日志）：
 *   adb logcat -v time Perf:V *:S
 *
 * 日志层级：
 *   I → 任务级、循环级、LLM 调用、工具调用
 *   D → 底层无障碍操作（getScreenTree / 手势）
 *   W → 重试、慢操作警告
 */
object PerfTracker {

    const val TAG = "Perf"

    /** getScreenTree 超过此阈值打警告 */
    private const val SLOW_SCREEN_TREE_MS = 300L

    /** 工具执行超过此阈值打警告 */
    private const val SLOW_TOOL_MS = 2000L

    /** LLM 调用首 token 超过此阈值打警告 */
    private const val SLOW_FIRST_TOKEN_MS = 5000L

    // ──────────────────────────────────────────
    // 任务级
    // ──────────────────────────────────────────

    fun taskStart(prompt: String) {
        val shortPrompt = prompt.take(80).replace('\n', ' ')
        Log.i(TAG, "━━━ TASK START ━━━ prompt=\"$shortPrompt\"")
    }

    fun taskEnd(
        status: String,
        iterations: Int,
        totalTokens: Int,
        elapsedMs: Long,
        toolStats: Map<String, LongArray>
    ) {
        val secs = "%.1f".format(elapsedMs / 1000.0)
        Log.i(TAG, "━━━ TASK END [$status] iterations=$iterations tokens=$totalTokens elapsed=${elapsedMs}ms (${secs}s)")
        printToolSummary(toolStats)
    }

    // ──────────────────────────────────────────
    // 循环迭代级
    // ──────────────────────────────────────────

    fun iterStart(iter: Int) {
        Log.i(TAG, "┌── ITER #$iter")
    }

    fun iterEnd(iter: Int, elapsedMs: Long, tokensThisRound: Int) {
        Log.i(TAG, "└── ITER #$iter done elapsed=${elapsedMs}ms tokens_round=$tokensThisRound")
    }

    // ──────────────────────────────────────────
    // LLM 调用级
    // ──────────────────────────────────────────

    fun llmCallStart(iter: Int, msgCount: Int, streaming: Boolean) {
        Log.i(TAG, "  [LLM]→ iter=#$iter messages=$msgCount streaming=$streaming")
    }

    fun llmFirstToken(iter: Int, elapsedMs: Long) {
        val warn = if (elapsedMs > SLOW_FIRST_TOKEN_MS) " ⚠SLOW" else ""
        Log.i(TAG, "  [LLM]⚡ first_token=${elapsedMs}ms$warn (iter #$iter)")
    }

    fun llmCallEnd(
        iter: Int,
        elapsedMs: Long,
        tokens: Int?,
        hasToolCalls: Boolean,
        attempt: Int
    ) {
        Log.i(TAG, "  [LLM]← iter=#$iter elapsed=${elapsedMs}ms tokens=$tokens hasTool=$hasToolCalls attempt=$attempt")
    }

    fun llmRetry(iter: Int, attempt: Int, delayMs: Long, reason: String) {
        Log.w(TAG, "  [LLM]↺ iter=#$iter attempt=$attempt delay=${delayMs}ms reason=${reason.take(60)}")
    }

    // ──────────────────────────────────────────
    // 工具调用级
    // ──────────────────────────────────────────

    fun toolCallStart(iter: Int, toolName: String, args: String) {
        val shortArgs = if (args.length > 120) args.take(120) + "…" else args
        Log.i(TAG, "  [TOOL]→ $toolName args=$shortArgs (iter #$iter)")
    }

    fun toolCallEnd(
        iter: Int,
        toolName: String,
        elapsedMs: Long,
        success: Boolean,
        resultPreview: String?
    ) {
        val status = if (success) "OK" else "FAIL"
        val preview = resultPreview?.take(100)?.replace('\n', ' ') ?: ""
        val warn = if (elapsedMs > SLOW_TOOL_MS) " ⚠SLOW" else ""
        Log.i(TAG, "  [TOOL]← $toolName [$status] elapsed=${elapsedMs}ms$warn result=\"$preview\" (iter #$iter)")
    }

    // ──────────────────────────────────────────
    // 无障碍服务底层操作
    // ──────────────────────────────────────────

    fun screenTree(elapsedMs: Long, lineCount: Int) {
        val warn = if (elapsedMs > SLOW_SCREEN_TREE_MS) " ⚠SLOW" else ""
        Log.d(TAG, "  [A11Y] getScreenTree elapsed=${elapsedMs}ms lines~=$lineCount$warn")
    }

    fun gesture(type: String, elapsedMs: Long, success: Boolean) {
        Log.d(TAG, "  [A11Y] gesture[$type] elapsed=${elapsedMs}ms success=$success")
    }

    fun screenshot(elapsedMs: Long, success: Boolean) {
        Log.d(TAG, "  [A11Y] takeScreenshot elapsed=${elapsedMs}ms success=$success")
    }

    // ──────────────────────────────────────────
    // 汇总打印
    // ──────────────────────────────────────────

    /**
     * 打印每个工具的调用次数 / 总耗时 / 平均耗时，按总耗时降序排列。
     * toolStats: toolName -> LongArray(totalMs, callCount)
     */
    private fun printToolSummary(toolStats: Map<String, LongArray>) {
        if (toolStats.isEmpty()) return
        val sb = StringBuilder()
        sb.append("  ┌─ TOOL STATS (sorted by total time)\n")
        toolStats.entries
            .filter { it.value[1] > 0 }
            .sortedByDescending { it.value[0] }
            .forEach { (name, stat) ->
                val totalMs = stat[0]
                val count = stat[1]
                val avgMs = totalMs / count
                sb.append("  │  %-28s calls=%-3d total=%-8s avg=%s\n".format(
                    name, count, "${totalMs}ms", "${avgMs}ms"
                ))
            }
        sb.append("  └─")
        Log.i(TAG, sb.toString())
    }
}
