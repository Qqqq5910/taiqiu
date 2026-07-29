# SwarmClaw

[中文文档](README_CN.md)

An AI-powered Android automation app that lets an LLM Agent control Android devices via natural language. Users send instructions through messaging channels (DingTalk, Feishu, QQ, Discord, Telegram), and the AI Agent autonomously executes device operations using a **State → Action → State** decision core.

## Screenshots

<p align="center">
  <img src="Screenshots/Home.jpg" width="300" alt="Home - Permission Management" />
  <img src="Screenshots/Setting.jpg" width="300" alt="Settings - LLM & Channel Config" />
</p>

## Architecture Overview

```
┌─────────────────────────────────────────────────────────┐
│                   Messaging Channels                     │
│  DingTalk  │  Feishu  │  QQ  │  Discord  │  Telegram    │
└──────────────────────┬──────────────────────────────────┘
                       │ Incoming message
                       ▼
              ┌─────────────────┐
              │  ChannelManager  │  Message routing & dispatch
              └────────┬────────┘
                       │
              ┌────────▼────────┐
              │ TaskOrchestrator │  Task lock & lifecycle mgmt
              └────────┬────────┘
                       │
              ┌────────▼────────┐
              │  AgentService    │  State → Action → State loop
              │                  │
              │  ┌────────────┐  │
              │  │  LLM Call  │◄─┼── LangChain4j (OpenAI / Anthropic)
              │  └─────┬──────┘  │
              │        │         │
              │  ┌─────▼──────┐  │
              │  │  Tool Exec │◄─┼── ToolRegistry → ClawAccessibilityService
              │  └─────┬──────┘  │
              │        │         │
              │   page_state     │  Auto-injected after every tool call
              │   feedback loop  │
              └────────┬────────┘
                       │
                       ▼
              Reply to user via channel
```

## Core Execution Flow

1. **User** sends a natural language message through any connected channel
2. **ChannelSetup** checks that the accessibility service is running
3. **TaskOrchestrator** acquires the task lock (single-task model) and presses Home to reset device state
4. **DefaultAgentService** enters the agent loop:
   - Injects current `page_state` (page type, button states, content summary) into the first user message
   - Calls LLM with tool definitions (via LangChain4j bridge)
   - Executes tools via **ToolRegistry** → **ClawAccessibilityService**
   - Automatically appends fresh `page_state` to every tool result — the LLM always knows the current UI state
   - Loops until the `finish` tool is called or max iterations reached
5. **Result** is sent back to the user through the same channel

## Agent System

### Decision Core: State → Action → State

Every LLM round follows three steps:

1. **Read state** — `page_state` JSON (page type, button states, content summary) is present in every message
2. **Choose best action** (priority order):
   - **Navigation** (`navigate_to`) — jump to the target page instantly
   - **High-level tools** (`browse_feed`, `comment_video`, `follow_author`, `visit_author`, `interact_live`, `search`) — one call, complete workflow; preferred when they satisfy the user need
   - **Raw control** (`tap`, `swipe`, `click_by_id`, `get_screen_info`) — low-level fallback only
3. **Observe new state** — tool result carries updated `page_state`; decide next step

### Agent Loop (`DefaultAgentService`)

- **Initial page_state**: Injected into the first user message in the same structured JSON format as post-tool results
- **Post-tool page_state**: Automatically appended to every tool result; adaptive wait (gesture tools observe A11Y events to calibrate delay, complex tools use fixed 500 ms)
- **LLM Call Retry**: Up to 3 attempts with exponential backoff (1 s → 2 s → 4 s); no retry on 401/403
- **Loop Detection**: 4-round sliding window of `(screenHash, toolCall)` fingerprints; identical rounds trigger a forced strategy change
- **Token Optimization**: Historical `get_screen_info` results are replaced with placeholders; only the most recent is kept

### LLM Integration

Pluggable LLM backends via `LlmClientFactory`:

| Provider | Client Class | Model Builder |
|----------|-------------|---------------|
| OpenAI-compatible | `OpenAiLlmClient` | `OpenAiChatModel` / `OpenAiStreamingChatModel` |
| Anthropic | `AnthropicLlmClient` | `AnthropicChatModel` / `AnthropicStreamingChatModel` |

Both streaming and non-streaming modes are supported. The HTTP layer uses a custom `OkHttpClientBuilderAdapter` instead of JDK HttpClient for Android compatibility.

**Configuration** (`AgentConfig`):
- `apiKey`: From local settings
- `baseUrl`: LLM endpoint (default: `https://api.openai.com/v1`)
- `modelName`: User-selectable
- `provider`: `OPENAI` (default) or `ANTHROPIC`
- `temperature`: 0.1 (deterministic output)
- `maxIterations`: 40
- `streaming`: Configurable (default: off)
- `thinkingEffort`: Optional reasoning level for compatible models (`low` / `medium` / `high` / `disabled`)

## Tool System

Tools are registered in `ToolRegistry` by device type. After every tool call, the registry:
1. Runs an adaptive wait (simple gesture tools observe A11Y events; complex tools wait 500 ms)
2. Calls `PageSemanticRegistry.getSnapshot()` to capture structured page state
3. Appends the snapshot under the `page_state` key in the tool result

### High-Level Tools (Preferred)
| Tool | Description |
|------|-------------|
| `navigate_to` | Jump to any primary tab from anywhere |
| `browse_feed` | Scroll video feed until a condition matches; stop on that video |
| `comment_video` | Open comment panel and post a generated comment |
| `follow_author` | Follow the current video's author |
| `visit_author` | Open author profile; optionally send a DM |
| `interact_live` | Enter a live room, watch, and optionally send a bullet comment |
| `search` | Search by keyword and return result list with tap coordinates |
| `wait_for_progress` | Wait for video playback to reach a target progress percentage |

### Common Raw-Control Tools
| Tool | Description |
|------|-------------|
| `get_screen_info` | Get full UI hierarchy tree for the LLM to analyze |
| `find_node_info` | Find elements by text or resource ID |
| `take_screenshot` | Capture current screen as PNG |
| `input_text` | Input text into the focused field |
| `open_app` | Open an app by package name |
| `get_installed_apps` | List installed applications |
| `press_back` / `press_home` | Navigate back / Go to home screen |
| `lock_screen` | Lock the screen |
| `wait` | Wait for a specified duration |
| `repeat_actions` | Repeat a set of actions |
| `finish` | Complete the task and return a summary |

### Phone-Specific Raw-Control Tools
| Tool | Description |
|------|-------------|
| `tap` | Tap at coordinates (x, y) |
| `long_press` | Long press at coordinates |
| `swipe` | Swipe from point A to point B |
| `click_by_text` | Click an element by visible text |
| `click_by_id` | Click an element by resource ID |

Each tool extends `BaseTool`, implements `execute(Map<String, Any>): ToolResult`, and provides bilingual (Chinese/English) descriptions with typed parameter declarations.

## Page Semantic System

`PageSemanticRegistry` maps detected page types to dedicated handlers that extract structured state:

| Handler | page_type | Extracted Fields |
|---------|-----------|-----------------|
| `FeedVideoHandler` | `feed_video` | `like_status`, `favorite_status`, `follow_status`, `video_title`, `author`, `screen_text` |
| `SearchVideoHandler` | `search_video` | Same as feed video |
| `LiveRoomHandler` | `live_room` | Live room info, interaction state |
| `SearchResultsHandler` | `search_results` | Result list with coordinates |
| `AuthorProfileHandler` | `author_profile` | Follower count, follow status |
| `MyProfileHandler` | `my_profile` | Profile info |
| `FeedCommentHandler` | `feed_comment_panel` | Comment panel state |

Node visibility filtering ensures only on-screen nodes are read (guards against ViewPager off-screen caching).

## Channel System

| Channel | Protocol | Required Credentials |
|---------|----------|---------------------|
| DingTalk | App Stream Client | Client ID + Client Secret |
| Feishu | OAPI SDK | App ID + App Secret |
| QQ | QQ Bot API | App ID + App Secret |
| Discord | Gateway WebSocket + REST | Bot Token |
| Telegram | Bot HTTP API | Bot Token |

Channel credentials can be configured via the in-app settings page or the LAN HTTP server (`http://<device-ip>:9527`).

## Accessibility Service

`ClawAccessibilityService` (Java) is the core device interaction layer:
- **Gestures**: Tap, swipe, long press via `dispatchGesture()`
- **Node Traversal**: UI hierarchy tree via `getRootInActiveWindow()`
- **Key Injection**: Home, Back, Recents via `performGlobalAction()`
- **Screenshot**: `takeScreenshot()` (requires Android 11+)
- **Event Classification**: Classifies A11Y events into `NONE / IN_PAGE / SCROLL / PAGE_TRANSITION` to drive adaptive post-tool waits

**Known Limitation**: Protected system windows (e.g., permission dialogs) block both node tree access and gesture injection. The agent detects this, takes a screenshot, and notifies the user to handle it manually.

## LAN Configuration Server

A NanoHTTPD-based HTTP server runs on port 9527 for convenient configuration from a PC browser:

| Endpoint | Method | Purpose |
|----------|--------|---------|
| `/` | GET | Configuration web page |
| `/api/channels` | GET/POST | Read/update channel credentials |
| `/api/llm` | GET/POST | Read/update LLM configuration |

Secrets are masked (only last 4 characters shown) when retrieved via GET. Debug builds additionally expose `/debug.html` with a tool execution console.

## Project Structure

```
app/src/main/java/com/apk/claw/android/
├── agent/                  # Agent loop, config, callbacks
│   ├── langchain/          # LangChain4j bridge & OkHttp adapter
│   └── llm/                # LLM clients (OpenAI, Anthropic)
├── base/                   # BaseActivity (screen density adaptation)
├── channel/                # Messaging channel handlers
│   ├── dingtalk/
│   ├── feishu/
│   ├── qqbot/
│   ├── discord/
│   └── telegram/
├── floating/               # Floating button UI manager
├── server/                 # LAN config & debug HTTP server
├── service/                # Accessibility, foreground, keep-alive services
├── tool/                   # Tool abstraction layer & registry
│   └── impl/               # Tool implementations (common/phone/TV)
│       └── page/           # Page semantic handlers & registry
├── ui/                     # Activities (splash, home, guide, settings)
├── utils/                  # KVUtils, XLog, formatting utilities
└── widget/                 # Custom UI components
```

## Build & Run

### Requirements

- Java 17+
- Android Studio (Ladybug or later recommended)
- Android SDK 36 (compile/target), min SDK 28

### Build

```bash
# Clone the repository
git clone https://github.com/swarmclaw/SwarmClaw.git
cd SwarmClaw

# Debug build
./gradlew assembleDebug

# Release build
./gradlew assembleRelease
```

### Setup

1. **Install** the APK on your Android device (Android 9+)
2. **Grant permissions** on the home screen — enable all required permissions (Accessibility Service, Notification, System Window, Battery Whitelist, File Access)
3. **Configure LLM** — go to Settings > LLM Config, fill in:
   - **API Key**: Your OpenAI or Anthropic API key
   - **Base URL**: LLM endpoint (default: `https://api.openai.com/v1`, change it if using a custom provider)
   - **Model Name**: e.g. `gpt-4o`, `claude-sonnet-4-20250514`
4. **Configure a channel** — go to Settings, pick at least one messaging channel (DingTalk / Feishu / QQ / Discord / Telegram), fill in the bot credentials
5. **Send a message** via the configured channel to start controlling your device

> **Tip**: You can also configure LLM and channel credentials from a PC browser via LAN Config. Enable it in Settings, then visit `http://<device-ip>:9527` on your PC.

## Key Dependencies

**AI / Agent**

| Dependency | Version | Purpose |
|------------|---------|---------|
| [LangChain4j](https://github.com/langchain4j/langchain4j) | 1.12.2 | Agent orchestration, tool definitions, LLM integration |

**Messaging Channels**

| Dependency | Version | Purpose |
|------------|---------|---------|
| [DingTalk Stream Client](https://github.com/open-dingtalk/dingtalk-stream-sdk-java) | 1.3.12 | DingTalk channel |
| [Feishu OAPI SDK](https://github.com/larksuite/oapi-sdk-java) | 2.5.3 | Feishu / Lark channel |

**Networking**

| Dependency | Version | Purpose |
|------------|---------|---------|
| [OkHttp](https://github.com/square/okhttp) | 4.12.0 | HTTP client for LLM calls |
| [Retrofit](https://github.com/square/retrofit) | 2.11.0 | REST API client |
| [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd) | 2.3.1 | LAN config & debug HTTP server |

**Storage & Utilities**

| Dependency | Version | Purpose |
|------------|---------|---------|
| [MMKV](https://github.com/Tencent/MMKV) | 2.3.0 | High-performance local key-value storage |
| [Gson](https://github.com/google/gson) | 2.13.2 | JSON serialization |
| [ZXing](https://github.com/zxing/zxing) | 3.5.3 | QR code generation |
| [UtilCode](https://github.com/Blankj/AndroidUtilCode) | 1.31.1 | Android utility functions |

**UI**

| Dependency | Version | Purpose |
|------------|---------|---------|
| [Glide](https://github.com/bumptech/glide) | 5.0.5 | Image loading |
| [FloatingX](https://github.com/Petterpx/FloatingX) | 2.3.7 | Floating window |
| [MultiType](https://github.com/drakeet/MultiType) | 4.3.0 | RecyclerView multi-type adapter |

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
