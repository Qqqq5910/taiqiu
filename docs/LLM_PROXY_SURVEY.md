# LLM 代理后端 (Proxy) 与 LangChain4j 云端存储调研文档

本文档整理了关于如何将 LangChain4j 驱动的手机端 Agent 数据（LLM 请求、工具调用、中间结果）存储到云端的方案，以及推荐的开源后端代理框架。

## 一、 LangChain4j 官方支持方案

LangChain4j 框架本身不直接提供“云存储”模块，但通过其提供的扩展接口，可以非常灵活地实现数据拦截与上报。

### 1. 自定义后端请求 (Custom Backend)
LangChain4j 的模型组件（如 `OpenAiChatModel`）支持通过 `baseUrl` 参数指定请求地址。
*   **实现方式**：将 `baseUrl` 指向自建的 Proxy 后端。
*   **作用**：后端代理可以透明地记录所有经过的流量。

### 2. 数据拦截接口 (Interception)
*   **ChatModelListener (推荐)**：
    *   这是最标准的拦截方式。通过实现 `onRequest` 和 `onResponse` 方法，可以获取到 LLM 的原始输入、回复内容以及 **ToolExecutionRequests (工具调用指令)**。
*   **AiService 观测性事件**：
    *   如果使用 `AiServices` 接口，可以订阅 `ToolExecutedEvent` 来获取工具执行的具体结果。
*   **OpenTelemetry (OTel)**：
    *   LangChain4j 正在集成 OTel 标准，支持将追踪数据（Traces）导出到第三方观测平台（如 LangSmith, Jaeger）。

---

## 二、 开源 LLM 代理框架对比

以下框架均支持：**模型转发（统一 OpenAI 格式）**、**身份认证**、**日志存储**。

| 方案名称 | 核心语言 | 推荐理由 | 存储与观测特色 |
| :--- | :--- | :--- | :--- |
| **One API / New API** | Go | **国内首选**，部署最简单，UI 友好。 | 记录请求/回复全文，自带 MySQL/SQLite 存储。 |
| **LiteLLM** | Python | **兼容性最强**，支持 100+ 模型，插件极其丰富。 | 可无缝对接 Langfuse，支持将 Tool Calls 导出到各种数据库。 |
| **Langfuse** | TS/Rust | **Agent 观测专家**，专门用于追踪复杂任务流。 | 以 Trace 链路形式展示“思考->工具调用->结果”全过程。 |
| **Bifrost** | Go | **极致性能**，适合高并发场景。 | 提供企业级审计日志（Audit Trails）。 |
| **ZIRI Gateway** | TS | **权限控制最细**，基于 AWS Cedar 策略。 | 内置实时成本监控和内容审计仪表盘。 |
| **LM Gate** | Go | **安全增强**，支持 MFA 和 JWT 认证。 | 日志分类存储（API/管理/安全），支持保留策略。 |

---

## 三、 推荐架构方案

根据您的需求，建议采用以下两种架构之一：

### 方案 A：快速落地型 (适合 90% 场景)
**架构**：`手机端 Agent` -> **`New API`** -> `真正 LLM`
*   **优势**：一个 Docker 镜像搞定一切。New API 负责生成不同的 Key 给不同设备，并自动把所有请求（含中间工具调用）存入数据库供后台查看。

### 方案 B：深度调优型 (开发调试必备)
**架构**：`手机端 Agent` -> **`LiteLLM (Proxy)`** -> **`Langfuse`** -> `真正 LLM`
*   **优势**：Langfuse 提供的可视化界面可以让你清晰地看到 Agent 为什么报错、工具返回的结果是否被模型正确理解。这是目前 Agent 开发的行业标准配置。

---

## 四、 实施建议

1.  **初步尝试**：建议先部署一个 **New API** 容器，将手机端的 `AgentConfig` 中的 `baseUrl` 修改为该地址。
2.  **数据采集**：在手机端代码中，建议实现一个简单的 `ChatModelListener`，将 `ToolExecutionResult` 异步发送到您的后端 API，以确保“中间结果”也能被结构化存储。
