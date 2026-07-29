# SwarmClaw

[English](README.md)

AI 驱动的 Android 自动化应用，通过自然语言让 LLM Agent 操控 Android 设备（手机）。用户通过消息渠道（钉钉、飞书、QQ、Discord、Telegram）发送指令，AI Agent 基于 **State → Action → State** 决策核心自主执行设备操作。

## 截图

<p align="center">
  <img src="Screenshots/Home.jpg" width="300" alt="首页 - 权限管理" />
  <img src="Screenshots/Setting.jpg" width="300" alt="设置 - LLM 与渠道配置" />
</p>

## 架构概览

```
┌─────────────────────────────────────────────────────────┐
│                      消息渠道                            │
│   钉钉  │  飞书  │  QQ  │  Discord  │  Telegram         │
└──────────────────────┬──────────────────────────────────┘
                       │ 收到消息
                       ▼
              ┌─────────────────┐
              │  ChannelManager  │  消息路由与分发
              └────────┬────────┘
                       │
              ┌────────▼────────┐
              │ TaskOrchestrator │  任务锁、生命周期管理
              └────────┬────────┘
                       │
              ┌────────▼────────┐
              │  AgentService    │  State → Action → State 循环
              │                  │
              │  ┌────────────┐  │
              │  │  LLM 调用  │◄─┼── LangChain4j (OpenAI / Anthropic)
              │  └─────┬──────┘  │
              │        │         │
              │  ┌─────▼──────┐  │
              │  │  工具执行   │◄─┼── ToolRegistry → ClawAccessibilityService
              │  └─────┬──────┘  │
              │        │         │
              │   page_state     │  每次工具调用后自动注入
              │   状态反馈循环    │
              └────────┬────────┘
                       │
                       ▼
              通过渠道回复用户
```

## 核心执行流程

1. **用户**通过任意已连接的渠道发送自然语言消息
2. **ChannelSetup** 校验无障碍服务是否已开启
3. **TaskOrchestrator** 获取任务锁（单任务模型），按 Home 键重置设备状态
4. **DefaultAgentService** 进入 Agent 循环：
   - 将当前 `page_state`（页面类型、按钮状态、内容摘要）注入首条用户消息
   - 调用 LLM 并传入工具定义（通过 LangChain4j 桥接层）
   - 通过 **ToolRegistry** → **ClawAccessibilityService** 执行工具
   - 每次工具调用后自动追加最新 `page_state`，LLM 始终掌握当前 UI 状态
   - 循环直到调用 `finish` 工具或达到最大迭代次数
5. **结果**通过同一渠道回复给用户

## Agent 系统

### 决策核心：State → Action → State

每一轮 LLM 决策遵循三步：

1. **读取状态** — 每条消息及工具返回均含 `page_state` JSON（页面类型、按钮状态、内容摘要）
2. **选择最优 Action**（优先级从高到低）：
   - **导航**（`navigate_to`）— 从任意位置一步跳转到目标页面
   - **高维操作**（`browse_feed` / `comment_video` / `follow_author` / `visit_author` / `interact_live` / `search`）— 封装完整流程，一步满足需求时优先使用
   - **原生控制**（`tap` / `swipe` / `click_by_id` / `get_screen_info` 等）— 高维操作无法覆盖时使用
3. **观察新状态** — 工具结果携带更新后的 `page_state`，据此决定下一步

### Agent 循环 (`DefaultAgentService`)

- **初始 page_state**：任务开始时注入到首条用户消息，格式与工具调用后返回的 `page_state` 完全一致
- **工具后 page_state**：每次工具执行后自动追加；简单手势工具通过 A11Y 事件分类自适应等待，复杂工具固定补充 500 ms
- **LLM 调用重试**：最多 3 次，指数退避（1s → 2s → 4s），遇到 401/403 不重试
- **死循环检测**：4 轮滑动窗口 `(screenHash, toolCall)` 指纹，完全相同时强制注入系统消息要求换策略
- **Token 优化**：历史 `get_screen_info` 结果替换为占位符，仅保留最近一次

### LLM 集成

通过 `LlmClientFactory` 实现可插拔 LLM 后端：

| 提供商 | 客户端类 | 模型构建器 |
|--------|---------|-----------|
| OpenAI 兼容 | `OpenAiLlmClient` | `OpenAiChatModel` / `OpenAiStreamingChatModel` |
| Anthropic | `AnthropicLlmClient` | `AnthropicChatModel` / `AnthropicStreamingChatModel` |

均支持流式和非流式模式。HTTP 层使用自定义 `OkHttpClientBuilderAdapter`（基于 OkHttp）替代 JDK HttpClient 以兼容 Android。

**配置项** (`AgentConfig`)：
- `apiKey`：来自本地设置
- `baseUrl`：LLM 端点（默认：`https://api.openai.com/v1`）
- `modelName`：用户可选
- `provider`：`OPENAI`（默认）或 `ANTHROPIC`
- `temperature`：0.1（确定性输出）
- `maxIterations`：40
- `streaming`：可配置（默认关闭）
- `thinkingEffort`：可选推理强度，适用于兼容模型（`low` / `medium` / `high` / `disabled`）

## 工具系统

工具按设备类型在 `ToolRegistry` 中注册。每次工具调用后，注册中心会：
1. 执行自适应等待（手势工具观察 A11Y 事件，复杂工具等待 500 ms）
2. 调用 `PageSemanticRegistry.getSnapshot()` 采集结构化页面状态
3. 将快照追加到工具结果的 `page_state` 字段

### 高维工具（优先使用）
| 工具 | 说明 |
|------|------|
| `navigate_to` | 从任意位置直接跳转到指定主页面 |
| `browse_feed` | 在视频流中滚动直到匹配条件，停在该视频 |
| `comment_video` | 打开评论框并发送自动生成的评论 |
| `follow_author` | 关注当前视频的作者 |
| `visit_author` | 进入博主主页，可选发送私信 |
| `interact_live` | 进入直播间，观看并可发弹幕 |
| `search` | 搜索关键词并返回结果列表及点击坐标 |
| `wait_for_progress` | 等待视频播放到指定进度百分比 |

### 通用原生工具
| 工具 | 说明 |
|------|------|
| `get_screen_info` | 获取完整 UI 层级树，供 AI 分析 |
| `find_node_info` | 通过文本或资源 ID 查找特定节点 |
| `take_screenshot` | 截取当前屏幕为 PNG |
| `input_text` | 向焦点输入框输入文本 |
| `open_app` | 通过包名打开应用 |
| `get_installed_apps` | 获取已安装应用列表 |
| `press_back` / `press_home` | 返回 / 回到桌面 |
| `lock_screen` | 锁屏 |
| `wait` | 等待指定时长 |
| `repeat_actions` | 重复执行一组操作 |
| `finish` | 完成任务并返回总结 |

### 手机专属原生工具
| 工具 | 说明 |
|------|------|
| `tap` | 点击指定坐标 (x, y) |
| `long_press` | 长按指定坐标 |
| `swipe` | 从 A 点滑动到 B 点 |
| `click_by_text` | 通过可见文字点击元素 |
| `click_by_id` | 通过资源 ID 点击元素 |

每个工具继承 `BaseTool`，实现 `execute(Map<String, Any>): ToolResult`，提供中英文双语描述和类型化参数声明。

## 页面语义系统

`PageSemanticRegistry` 将检测到的页面类型映射到专属处理器，提取结构化状态：

| 处理器 | page_type | 提取字段 |
|--------|-----------|---------|
| `FeedVideoHandler` | `feed_video` | `like_status`, `favorite_status`, `follow_status`, `video_title`, `author`, `screen_text` |
| `SearchVideoHandler` | `search_video` | 同推荐流视频 |
| `LiveRoomHandler` | `live_room` | 直播间信息、互动状态 |
| `SearchResultsHandler` | `search_results` | 结果列表及坐标 |
| `AuthorProfileHandler` | `author_profile` | 粉丝数、关注状态 |
| `MyProfileHandler` | `my_profile` | 个人主页信息 |
| `FeedCommentHandler` | `feed_comment_panel` | 评论面板状态 |

节点可见性过滤确保只读取屏幕内节点，防止 ViewPager 屏幕外缓存节点干扰状态读取。

## 渠道系统

| 渠道 | 协议 | 所需凭证 |
|------|------|----------|
| 钉钉 | App Stream Client | Client ID + Client Secret |
| 飞书 | OAPI SDK | App ID + App Secret |
| QQ | QQ Bot API | App ID + App Secret |
| Discord | Gateway WebSocket + REST | Bot Token |
| Telegram | Bot HTTP API | Bot Token |

渠道凭证可通过应用内设置页或局域网 HTTP 服务器（`http://<设备IP>:9527`）配置。

## 无障碍服务

`ClawAccessibilityService`（Java）是设备交互的核心层：
- **手势操作**：通过 `dispatchGesture()` 实现点击、滑动、长按
- **节点遍历**：通过 `getRootInActiveWindow()` 获取 UI 层级树
- **按键注入**：通过 `performGlobalAction()` 实现 Home、返回、最近任务
- **截屏**：`takeScreenshot()`（需 Android 11+）
- **事件分类**：将 A11Y 事件分类为 `NONE / IN_PAGE / SCROLL / PAGE_TRANSITION`，驱动工具调用后的自适应等待

**已知限制**：系统保护窗口（如权限弹窗）会同时阻止节点树读取和手势注入。Agent 检测到此情况后会截图通知用户手动处理。

## 局域网配置服务器

基于 NanoHTTPD 的 HTTP 服务器运行在端口 9527，方便通过 PC 浏览器配置设备：

| 端点 | 方法 | 用途 |
|------|------|------|
| `/` | GET | 配置页面 |
| `/api/channels` | GET/POST | 读取/更新渠道凭证 |
| `/api/llm` | GET/POST | 读取/更新 LLM 配置 |

通过 GET 获取时，敏感信息做脱敏处理（仅显示末尾 4 位）。Debug 构建额外提供 `/debug.html` 工具调试控制台。

## 项目结构

```
app/src/main/java/com/apk/claw/android/
├── agent/                  # Agent 循环、配置、回调
│   ├── langchain/          # LangChain4j 桥接层 & OkHttp 适配器
│   └── llm/                # LLM 客户端 (OpenAI, Anthropic)
├── base/                   # BaseActivity（屏幕密度适配）
├── channel/                # 消息渠道处理器
│   ├── dingtalk/
│   ├── feishu/
│   ├── qqbot/
│   ├── discord/
│   └── telegram/
├── floating/               # 悬浮球 UI 管理
├── server/                 # 局域网配置 & 调试 HTTP 服务器
├── service/                # 无障碍服务、前台服务、保活服务
├── tool/                   # 工具抽象层 & 注册中心
│   └── impl/               # 工具实现 (通用/手机/电视)
│       └── page/           # 页面语义处理器 & 注册中心
├── ui/                     # Activity（启动页、首页、引导页、设置）
├── utils/                  # KVUtils, XLog, 格式化工具
└── widget/                 # 自定义 UI 组件
```

## 构建与运行

### 环境要求

- Java 17+
- Android Studio（建议 Ladybug 或更高版本）
- Android SDK 36（编译/目标），最低 SDK 28

### 编译

```bash
# 克隆仓库
git clone https://github.com/swarmclaw/SwarmClaw.git
cd SwarmClaw

# Debug 构建
./gradlew assembleDebug

# Release 构建
./gradlew assembleRelease
```

### 配置与使用

1. **安装** APK 到 Android 设备（Android 9+）
2. **授权** — 在首页依次开启所有必要权限（无障碍服务、通知权限、悬浮窗、电池白名单、文件访问）
3. **配置 LLM** — 进入 设置 > LLM Config，填写：
   - **API Key**：你的 OpenAI 或 Anthropic API Key
   - **Base URL**：LLM 接口地址（默认 `https://api.openai.com/v1`，使用第三方服务商请修改）
   - **Model Name**：例如 `gpt-4o`、`claude-sonnet-4-20250514`
4. **配置渠道** — 进入设置，选择至少一个消息渠道（钉钉 / 飞书 / QQ / Discord / Telegram），填写机器人凭证
5. **发送消息** — 通过已配置的渠道发送消息，即可开始控制设备

> **提示**：你也可以通过局域网在 PC 浏览器上配置。在设置中开启 LAN Config，然后在 PC 上访问 `http://<设备IP>:9527`。

## 主要依赖

**AI / Agent**

| 依赖 | 版本 | 用途 |
|------|------|------|
| [LangChain4j](https://github.com/langchain4j/langchain4j) | 1.12.2 | Agent 编排、工具定义、LLM 集成 |

**消息渠道**

| 依赖 | 版本 | 用途 |
|------|------|------|
| [DingTalk Stream Client](https://github.com/open-dingtalk/dingtalk-stream-sdk-java) | 1.3.12 | 钉钉渠道 |
| [Feishu OAPI SDK](https://github.com/larksuite/oapi-sdk-java) | 2.5.3 | 飞书渠道 |

**网络**

| 依赖 | 版本 | 用途 |
|------|------|------|
| [OkHttp](https://github.com/square/okhttp) | 4.12.0 | HTTP 客户端（LLM 调用） |
| [Retrofit](https://github.com/square/retrofit) | 2.11.0 | REST API 客户端 |
| [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd) | 2.3.1 | 局域网配置 & 调试 HTTP 服务器 |

**存储 & 工具**

| 依赖 | 版本 | 用途 |
|------|------|------|
| [MMKV](https://github.com/Tencent/MMKV) | 2.3.0 | 高性能本地键值存储 |
| [Gson](https://github.com/google/gson) | 2.13.2 | JSON 序列化 |
| [ZXing](https://github.com/zxing/zxing) | 3.5.3 | 二维码生成 |
| [UtilCode](https://github.com/Blankj/AndroidUtilCode) | 1.31.1 | Android 工具函数库 |

**UI**

| 依赖 | 版本 | 用途 |
|------|------|------|
| [Glide](https://github.com/bumptech/glide) | 5.0.5 | 图片加载 |
| [FloatingX](https://github.com/Petterpx/FloatingX) | 2.3.7 | 悬浮窗 |
| [MultiType](https://github.com/drakeet/MultiType) | 4.3.0 | RecyclerView 多类型适配器 |

## License

```
Copyright 2026 SwarmClaw

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
