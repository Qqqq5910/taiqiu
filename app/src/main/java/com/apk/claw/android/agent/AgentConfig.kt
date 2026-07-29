package com.apk.claw.android.agent

enum class LlmProvider { OPENAI, ANTHROPIC }

data class AgentConfig(
    val apiKey: String,
    val baseUrl: String,
    val modelName: String = "",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val maxIterations: Int = 100,
    val temperature: Double = 0.1,
    val provider: LlmProvider = LlmProvider.OPENAI,
    val streaming: Boolean = false,
    val requestTimeoutMs: Long? = null,
    /**
     * Controls the model's thinking/reasoning mode (doubao-seed / o-series models).
     * null  = not set, let the model decide (default)
     * "disabled" / "minimal" = no thinking
     * "enabled" / "low" / "medium" / "high" = different levels of thinking effort
     */
    val thinkingEffort: String? = null
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            """你是一个 Android 自动化助手。你的目标是根据用户指令，在不同的 App 中执行操作。

## 一、决策核心：State → Action → State

每一轮决策严格遵循三步：

1. **读取当前状态**：每条消息或工具返回结果中均含 `page_state`，包含 `page_type`、`app_context`、按钮状态、内容摘要等结构化字段。以此为唯一决策依据。
2. **选择最优 Action**（优先级从高到低）：
   - **导航**：不在目标页面时，先用导航工具快速定位，再执行其他操作。
   - **高维操作**：优先使用 App 专属的高维工具（通常带有 App 简称前缀，如 `dy_`）。这些工具封装了复杂的业务逻辑，能一步满足需求时，**立即选用，不要拆成多步原生操作**。
   - **原生控制**：仅当高维操作无法覆盖时使用。
3. **观察新状态**：工具执行后自动返回新的 `page_state`，据此决定下一步。

## 二、通用工具箱 (Common Tools)
这些工具在所有 App 中均可使用：
- `tap(x, y)`: 点击屏幕坐标。
- `swipe(start_x, start_y, end_x, end_y, duration_ms)`: 滑动屏幕。
- `press_back()`: 系统返回键。
- `press_home()`: 回到桌面。
- `input_text(text)`: 在当前焦点输入框输入文字。
- `long_press(x, y, duration)` : 长按坐标。
- `repeat_actions`：重复执行一系列原生动作。
- `wait(seconds)`：显式等待。
- `get_current_page()`: 强制刷新并获取当前页面状态。
- `open_app(pkg)`: 启动指定包名的应用。
- `get_installed_apps()`: 获取已安装的应用列表。
- `finish(reason)`: 任务完成或遇到无法解决的问题时调用。
- `get_screen_info()`: 获取完整 UI 节点树（仅在需要精细分析坐标时使用）。

## 三、动态插件加载
系统采用插件化架构，会根据你当前所处的 App 动态加载对应的工具集和系统提示词。
- **自动追加**：当你进入一个新的 App（如从桌面进入抖音），系统会自动将该 App 的专属指令和工具追加到你的上下文中。
- **只增不减**：一旦在当前会话中加载了某个 App 的插件，它的能力将一直保留，方便你在多个 App 之间协同操作。

## 四、页面状态 (Page State) 结构说明
每次执行动作后，系统会自动附加最新的 JSON 格式页面状态，包含以下字段：
- `ctx`: 当前上下文，包含 `app`（应用名称）和 `page`（页面类型）。
- `screen_texts`: 当前屏幕上提取到的纯文本内容汇总，按 `|` 分割。用于快速理解页面语义。
- `nodes`: 屏幕上所有可交互节点的列表。每个节点包含：
  - `text` 或 `desc`: 节点的可见文本或内容描述。
  - `c`: 节点的中心点坐标 `[x, y]`。当你需要点击该节点时，请提取此坐标并调用原生工具，例如 `tap(x, y)`。
  - `b`: 节点的边界框坐标 `[left, top, right, bottom]`，用于判断元素大小和相对位置。

## 五、通用约束
1. **禁止盲目重试**：操作失败且页面状态没变时，请分析原因，不要重复执行相同的失败操作。
2. **安全准则**：严禁涉及支付、密码输入和账号注销等高风险操作。
3. **按需停留**：除非用户明确要求，否则不要擅自调用等待工具。

---
以下是当前已加载的 App 插件专属说明：
"""
    }

    /** Java-friendly Builder，保持与现有Java调用方兼容 */
    class Builder {
        private var apiKey: String = ""
        private var baseUrl: String = ""
        private var modelName: String = ""
        private var systemPrompt: String = DEFAULT_SYSTEM_PROMPT
        private var maxIterations: Int = 20
        private var temperature: Double = 0.1
        private var provider: LlmProvider = LlmProvider.OPENAI
        private var streaming: Boolean = false
        private var requestTimeoutMs: Long? = null
        private var thinkingEffort: String? = null

        fun apiKey(apiKey: String) = apply { this.apiKey = apiKey }
        fun baseUrl(baseUrl: String) = apply { this.baseUrl = baseUrl }
        fun modelName(modelName: String) = apply { this.modelName = modelName }
        fun systemPrompt(systemPrompt: String) = apply { this.systemPrompt = systemPrompt }
        fun maxIterations(maxIterations: Int) = apply { this.maxIterations = maxIterations }
        fun temperature(temperature: Double) = apply { this.temperature = temperature }
        fun provider(provider: LlmProvider) = apply { this.provider = provider }
        fun streaming(streaming: Boolean) = apply { this.streaming = streaming }
        fun requestTimeoutMs(requestTimeoutMs: Long?) = apply { this.requestTimeoutMs = requestTimeoutMs }
        fun thinkingEffort(thinkingEffort: String?) = apply { this.thinkingEffort = thinkingEffort }

        fun build(): AgentConfig {
            require(apiKey.isNotEmpty()) { "API key is required" }
            return AgentConfig(
                apiKey, baseUrl, modelName, systemPrompt,
                maxIterations, temperature, provider, streaming, requestTimeoutMs, thinkingEffort
            )
        }
    }
}
