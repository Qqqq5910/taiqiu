# v2 开发规范

> 目的：约束后续所有 `v2` 页面、组件、导航、数据接入都严格遵守同一套实现方式，减少架构漂移、UI 层越权、数据流断裂和风格不一致。

## 适用范围

本规范适用于以下目录下的所有新增代码：

- `app/src/main/java/com/apk/claw/android/v2/core`
- `app/src/main/java/com/apk/claw/android/v2/navigation`
- `app/src/main/java/com/apk/claw/android/v2/integration`
- `app/src/main/java/com/apk/claw/android/v2/feature/**`

## 核心原则

- **单向数据流**：用户动作进入 `ViewModel`，状态由 `ViewModel` 输出，UI 只消费状态
- **状态驱动 UI**：`Screen` 只根据 `UiState` 渲染，不直接驱动业务
- **关注点分离**：导航、渲染、业务、系统交互、网络解析各自留在固定层
- **新旧隔离**：`v2` 不破坏旧 XML 页面，优先并存接入、逐步替换
- **兼容现有视觉**：颜色、排版、尺寸、inset 必须与现有体系兼容

## 标准文件结构

每个 `v2` 功能页面默认采用以下结构：

- `XxxActivity.kt`
  - 页面宿主与启动入口
- `XxxDestination.kt`
  - 类型安全导航定义
- `XxxRoute.kt`
  - 连接 `ViewModel`、导航参数和 `Screen`
- `XxxScreen.kt`
  - 纯 UI 渲染层
- `XxxViewModel.kt`
  - 状态、事件、异步请求、状态归并
- `XxxUiState.kt`
  - 页面状态模型
- `XxxAction.kt`
  - 用户动作模型

如果页面非常简单，也不允许把这些职责随意混到一个文件里；最多只能合并非常轻的 `Action` / `UiState`，不能把 `Screen`、`Route`、`ViewModel` 合并。

## 目录职责约束

### `v2/core`

只能放：

- `ComposeBaseActivity`
- 主题、颜色、排版、间距、`Pt` 尺寸桥接
- 可跨页面复用的基础组件
- 通用平台桥接能力

不能放：

- 具体业务页面逻辑
- 页面专属状态与事件
- 页面专属接口解析代码

### `v2/navigation`

只能放：

- `NavHost`
- destination 注册
- 通用导航扩展

不能放：

- 页面业务逻辑
- DTO 解析
- 系统服务调用

### `v2/integration`

只能放：

- 对现有 `appViewModel`、`TaskOrchestrator`、`ToolRegistry`、`ChannelManager`、`ConfigServerManager` 的适配
- 对系统 API、服务、权限状态的适配
- 对 Retrofit / DTO / mapper 的适配

不能放：

- Compose UI 代码
- 与页面渲染强耦合的逻辑

### `v2/feature/<feature>`

只能放当前 feature 自己的页面代码与状态模型，不能跨 feature 乱放共享逻辑。跨页面复用的内容必须上移到 `core` 或 `integration`。

## UI 层规范

### `Screen`

必须满足：

- 只接收 `uiState`
- 只通过事件回调把用户动作上抛
- 尽量保持无状态
- 不直接依赖 `Context`、`Activity`、`View`
- 不直接发请求
- 不直接解析导航参数
- 不直接访问全局单例和底层服务

禁止行为：

- 在 `Screen` 里直接调 `appViewModel`
- 在 `Screen` 里直接调 `TaskOrchestrator`
- 在 `Screen` 里直接调 `ToolRegistry`
- 在 `Screen` 里直接调 `Settings`、`ForegroundService`、`ClawAccessibilityService`
- 在 `Screen` 里直接解析 JSON 或 DTO

### `Route`

必须满足：

- 从 `ViewModel` 读取 `uiState`
- 用 `collectAsStateWithLifecycle()` 消费状态
- 处理导航参数到页面状态的桥接
- 把事件回调下发给 `Screen`

禁止行为：

- 在 `Route` 中堆复杂业务逻辑
- 在 `Route` 中直接手动解析网络返回

### `ViewModel`

必须满足：

- 统一暴露单一 `uiState: StateFlow<UiState>`
- 处理用户 `Action`
- 调用 `integration` / repository / use case
- 归并加载态、成功态、失败态

建议：

- 页面简单时由 `ViewModel -> integration`
- 页面复杂或跨页面复用时由 `ViewModel -> use case -> integration`

禁止行为：

- 直接输出原始 DTO 给 UI
- 手动拆 JSON 字符串
- 把系统服务调用散落在多个页面 `ViewModel`

## 导航规范

- 导航默认采用 `type-safe Navigation Compose`
- destination 必须使用 `@Serializable`
- 无参页面优先使用 `object`
- 有参页面使用轻量 `data class`
- 导航参数只传 `id`、`tab`、`filter` 这类轻量值
- 复杂对象进入目标页后由 `ViewModel` 再加载
- `SavedStateHandle.toRoute<T>()` 作为默认取参方式

禁止行为：

- 通过导航传 DTO
- 通过导航传原始 JSON
- 通过导航传超大对象或临时拼装对象

## 数据与序列化规范

### 默认方案

- request DTO：`@Serializable`
- response DTO：`@Serializable`
- Retrofit：`kotlinx.serialization` converter
- Json：统一配置
  - `ignoreUnknownKeys = true`
  - `coerceInputValues = true`

### DTO 分层规则

- `NetworkXxxDto`：只负责自动解析
- `Xxx` / `XxxUiModel`：只给业务 / UI 使用
- 映射位置：`v2/integration/network` 或 data 层

禁止行为：

- DTO 直接进入 `Screen`
- 在 `Route` / `ViewModel` 手动 `JSONObject` 拆字段
- request / response 字段差异不用 `@SerialName` 而靠手写字符串兼容

## 与现有系统交互规范

所有以下能力都必须通过 `v2/integration/*` 包装后再给 `ViewModel` 使用：

- `appViewModel`
- `TaskOrchestrator`
- `ToolRegistry`
- `AgentService`
- `ChannelManager`
- `ConfigServerManager`
- `ForegroundService`
- `ClawAccessibilityService`
- 系统 `Settings` API
- 权限状态查询与申请跳转

目标是让以后替换实现时，只改 integration，不改 UI 层。

## 视觉与适配规范

- 必须优先桥接当前 `Theme.SwarmClaw`、`colors.xml`、`type.xml`
- 必须复用统一 spacing token
- 必须通过统一 `Pt` 桥接和当前 `402` 宽设计体系对齐
- 必须使用统一的系统栏 inset 策略

禁止行为：

- 新页面直接使用 Compose 默认主题而不接现有 token
- 大量硬编码 `dp/sp`
- 同一页面混用 Activity 顶部补位和 Compose 顶部补位

## 新增一个 v2 页面时的标准流程

1. 先在 `v2/feature/<feature>` 下建立标准文件结构
2. 定义 `Destination` 与导航参数
3. 定义 `UiState` 与 `Action`
4. 先写 `Screen` 的静态渲染骨架
5. 再写 `Route`，接上 `collectAsStateWithLifecycle()`
6. 再写 `ViewModel` 状态与事件处理
7. 如需现有系统能力，先补 `v2/integration/<feature>`
8. 如需网络请求，先定义 DTO、Json、mapper，再接入 `ViewModel`
9. 接入 `ComposeBaseActivity` / `NavHost`
10. 做最小验证，确认旧页面不受影响
11. 更新 `docs/v2_TASK_TRACKER.md`

## 提交前强制自检

每次提交 `v2` 相关代码前，至少检查以下问题：

- 目录是否仍符合 `core / navigation / integration / feature` 边界
- 页面是否仍采用 `Destination / Route / Screen / ViewModel / UiState / Action`
- `Screen` 是否保持无状态
- 状态是否通过 `StateFlow + collectAsStateWithLifecycle()` 消费
- 导航是否为类型安全导航
- DTO 是否只停留在 `integration` / data 层
- 是否完全避免在 UI 层手动解析 JSON
- 是否完全避免 `Screen` 直接访问服务、系统 API、全局单例
- 是否复用 `Pt`、theme token、统一 inset 策略
- 是否已更新任务台账状态

## 需要先确认再实施的场景

遇到以下情况，必须先确认，不能直接实现：

- 首页入口切换方案发生变化
- `v2` 首批页面要不要直接建设统一 `NavHost`
- 是否将旧网络层从 `Gson` 一次性迁到 `kotlinx.serialization`
- 某个页面确实需要突破既定结构边界
- 某个系统能力找不到合适的 `integration` 封装方式

## 相关文档

- 任务台账：`docs/v2_TASK_TRACKER.md`
- 页面模板规范：`docs/v2_PAGE_TEMPLATE_GUIDE.md`

## 长期治理建议

如果后续要进一步保证 `v2` 不跑偏，建议继续补以下机制：

- 把 `docs/v2_PAGE_TEMPLATE_GUIDE.md` 继续升级成真正的代码脚手架模板，避免人工手写结构出错
- 引入 `Detekt` / 自定义 lint，检查 UI 层越权访问
- 增加 code review checklist，把本规范转成 PR 门禁
- 为 `v2` 目录补独立 README 或模块级开发说明
- 当 `v2` 页面增多后，再收口为统一 `NavHost` 与更清晰的 feature 导航注册
