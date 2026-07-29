package com.apk.claw.android.agent.llm

import com.apk.claw.android.agent.AgentConfig
import com.apk.claw.android.agent.DefaultAgentService
import com.apk.claw.android.agent.LlmProvider
import com.apk.claw.android.agent.langchain.http.OkHttpClientBuilderAdapter
import java.time.Duration

object LlmClientFactory {

    fun create(config: AgentConfig): LlmClient {
        val httpClientBuilder = OkHttpClientBuilderAdapter().apply {
            config.requestTimeoutMs?.takeIf { it > 0 }?.let { timeoutMs ->
                val timeout = Duration.ofMillis(timeoutMs)
                connectTimeout(timeout.coerceAtMost(Duration.ofSeconds(15)))
                readTimeout(timeout)
                callTimeout(timeout)
            }
            if (DefaultAgentService.FILE_LOGGING_ENABLED && DefaultAgentService.FILE_LOGGING_CACHE_DIR != null) {
                setFileLoggingEnabled(true, DefaultAgentService.FILE_LOGGING_CACHE_DIR)
            }
        }
        return when (config.provider) {
            LlmProvider.OPENAI -> OpenAiLlmClient(config, httpClientBuilder)
            LlmProvider.ANTHROPIC -> AnthropicLlmClient(config, httpClientBuilder)
        }
    }
}
