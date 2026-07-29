package com.apk.claw.android.agent

interface AgentService {
    fun initialize(config: AgentConfig)
    fun updateConfig(config: AgentConfig)
    /**
     * @param userPrompt  用户指令原文
     * @param metadata    附加元数据，如 feishu_user_id、channel 等，用于保存运行记录
     */
    fun executeTask(userPrompt: String, metadata: Map<String, String> = emptyMap(), callback: AgentCallback)
    fun cancel()
    fun shutdown()
    fun isRunning(): Boolean
}
