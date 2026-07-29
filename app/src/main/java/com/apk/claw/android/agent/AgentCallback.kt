package com.apk.claw.android.agent

import com.apk.claw.android.log.LangfuseEventEnvelope
import com.apk.claw.android.tool.ToolResult

interface AgentCallback {
    /** 新的一轮 Agent Loop 开始 */
    fun onLoopStart(round: Int)

    fun onThinking(round: Int, thought: String)

    fun onToolCall(round: Int, toolId: String, toolName: String, parameters: String)

    fun onToolResult(round: Int, toolId: String, toolName: String, result: ToolResult)

    /**
     * 任务正常结束（完成、取消、超限）。
     *
     * @param status    "COMPLETE" | "FINISH" | "CANCELLED" | "MAX_ITER"
     * @param callTrace Langfuse 批量事件（已含 trace-create / span / generation）
     */
    fun onComplete(
        round:       Int,
        finalAnswer: String,
        totalTokens: Int,
        callTrace:   List<LangfuseEventEnvelope>,
        status:      String = "COMPLETE",
    )

    /**
     * 任务因异常失败（LLM API 错误、运行时异常等）。
     *
     * @param callTrace Langfuse 批量事件；预检或意外异常时可能为空列表
     */
    fun onError(
        round:       Int,
        error:       Exception,
        totalTokens: Int,
        callTrace:   List<LangfuseEventEnvelope> = emptyList(),
    )

    /**
     * 任务被系统弹窗阻断。
     *
     * @param callTrace Langfuse 批量事件
     */
    fun onSystemDialogBlocked(
        round:       Int,
        totalTokens: Int,
        callTrace:   List<LangfuseEventEnvelope> = emptyList(),
    )
}
