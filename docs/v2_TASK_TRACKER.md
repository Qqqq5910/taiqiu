# v2 Compose 任务台账

> 目的：用一个本地文件持续记录 `v2` 相关任务、当前状态、完成标准，以及保证后续 `v2` 代码严格遵循最佳实践的执行约束。

## 使用规则

- 每开始一个任务，先把状态改成 `in_progress`
- 每完成一个任务，立即更新为 `completed`，并补一行完成说明
- 如果任务被阻塞，改成 `blocked`，写明阻塞原因和待确认事项
- 如果任务范围变化，先更新本文件，再继续执行
- 任一 `v2` 代码实现前，先对照本文档的“最佳实践强约束”和“提交前门禁”自检
- 任一 `v2` 页面、组件、导航、数据接入实现前，先阅读：`docs/v2_DEVELOPMENT_GUIDE.md`
- 任一新增 `v2` 页面实现前，先阅读：`docs/v2_PAGE_TEMPLATE_GUIDE.md`

## 状态枚举

- `pending`：未开始
- `in_progress`：进行中
- `blocked`：被阻塞，等待确认或前置条件
- `completed`：已完成
- `cancelled`：取消或不再执行

## 总任务清单

| ID | 任务 | 状态 | 产出 | 完成说明 |
|---|---|---|---|---|
| T1 | 补齐 Kotlin Android、Compose、Navigation、Serialization 构建链 | `completed` | `gradle/libs.versions.toml`、`app/build.gradle.kts` | Compose / Navigation / Serialization 构建链已落地，并修正 `LangChain4j` 版本与 `http-client` 依赖一致性。 |
| T2 | 建立顶层 `v2` 包、`ComposeBaseActivity` 与系统栏策略 | `completed` | `v2/core`、`v2/integration`、`v2/navigation`、`ComposeBaseActivity.kt` | `v2` 顶层目录、Compose 宿主 Activity 与沉浸式系统栏策略已建立。 |
| T3 | 建立主题、`pt` 适配、Json/Retrofit 自动解析规范 | `completed` | `SwarmClawTheme.kt`、`Pt.kt`、`v2/integration/network` | 主题、`pt` 到 Compose 单位桥接、`kotlinx.serialization`/Retrofit 适配已完成。 |
| T4 | 固定 `v2` 页面模板、导航规则与 integration 边界 | `completed` | `Destination/Route/Screen/ViewModel/UiState/Action` 模板 | 模板页、类型安全导航、Route/Screen/ViewModel 边界已落地。 |
| T5 | 设计并落地首页 `v2` 重写与入口替换路径 | `completed` | `v2/feature/home`、`v2/integration/home` | `V2HomeActivity`、Home integration 占位骨架与入口替换策略已建好。 |
| T6 | 补最小基础组件与模板页并完成验证 | `completed` | `ClawTopBar.kt`、`ClawButton.kt`、`ClawTextField.kt`、模板页 | 基础组件已接入模板页，`compileDebugKotlin` 与两条 `v2` 单测已通过。 |
| T7 | 新增 v2 登录页、真实短信登录链路与启动分流 | `completed` | `v2/feature/login`、`v2/integration/login`、`v2/integration/network`、`SplashActivity.kt`、`KVUtils.kt` | 已接入真实短信 send/login/refresh/logout API、业务 API Base URL、结构化登录态持久化、启动恢复与 401 刷新基础设施，并补齐核心单测。 |

## 当前已确认决策

- 首页替换策略：先新增 `V2HomeActivity` 并存验证，再切换启动入口
- 序列化策略：第一阶段只对 `v2` 新页面 / 新接口启用 `kotlinx.serialization`
- 旧网络层策略：现有 `Gson` 可与 `v2` 新序列化方案并存，暂不强制全量迁移
- 页面目录策略：所有新增 Compose 代码统一进入 `app/src/main/java/com/apk/claw/android/v2`
- 架构策略：`v2` 默认遵守 `Destination + Route + Screen + ViewModel + UiState + Action`

## v2 最佳实践强约束

以下规则不是建议，而是 `v2` 默认执行规范。以后新增 `v2` 页面、组件、导航、数据接入时，都必须满足：

### 1. 目录与职责约束

- `v2/core` 只放宿主、主题、token、基础组件、平台级桥接
- `v2/navigation` 只放导航定义、`NavHost`、destination 注册
- `v2/integration` 只放对现有 `agent` / `tool` / `channel` / `server` / `service` / 网络层的适配
- `v2/feature/<feature>` 只放该页面的 `Activity`、`Destination`、`Route`、`Screen`、`ViewModel`、`UiState`、`Action`
- 不允许把业务逻辑直接堆到 `Screen` 或 `Activity`

### 2. UI 架构约束

- `Screen` 必须尽量保持无状态，只接收 `uiState` 和事件回调
- `Route` 负责连接 `ViewModel`、导航参数、`Screen`
- `ViewModel` 负责状态、异步请求、事件处理、状态归并
- 页面统一由单一 `uiState: StateFlow<UiState>` 暴露状态
- Compose 状态消费统一用 `collectAsStateWithLifecycle()`
- 用户点击、输入、刷新、重试、加载更多统一建模为 `Action`

### 3. 导航约束

- 导航默认采用 `type-safe Navigation Compose`
- destination 必须使用 `@Serializable object` 或 `@Serializable data class`
- 导航参数只允许传轻量值，如 `id`、`tab`、`filter`
- 禁止通过导航直接传大对象、DTO、原始 JSON
- 复杂对象必须在目标页进入后由 `ViewModel` 加载

### 4. 数据与序列化约束

- `v2` 的 request / response DTO 默认使用 `@Serializable`
- Retrofit 默认接 `kotlinx.serialization` converter
- 统一 `Json` 配置至少包含：
  - `ignoreUnknownKeys = true`
  - `coerceInputValues = true`
- 有字段名差异必须使用 `@SerialName`
- DTO 不能直接透传到 `Screen`
- DTO 到 domain / UI model 的映射必须放在 `v2/integration` 或 data 层
- 禁止在 `Screen`、`Route`、`ViewModel` 中手动解析 JSON

### 5. 现有系统交互约束

- `Screen` 不允许直接调用 `appViewModel`
- `Screen` 不允许直接调用 `TaskOrchestrator`
- `Screen` 不允许直接调用 `ToolRegistry`
- `Screen` 不允许直接调用系统 `Settings` API、`ForegroundService`、`ClawAccessibilityService`
- 上述能力都必须经由 `v2/integration/*` 或 `ViewModel` 暴露

### 6. 视觉与适配约束

- 新页面必须复用现有语义色、排版、圆角、间距体系
- `v2` 页面必须通过统一 `Pt` 桥接与当前 `402` 宽设计体系对齐
- 不允许在 `v2` 页面中大面积混用随意 `dp/sp` 与 `pt` 体系
- 系统栏 inset 只能有一个来源，禁止 Activity 补位和 Compose 补位同时生效

## 提交前门禁

每次新增或修改 `v2` 代码前后，都必须检查以下清单：

- 是否仍在 `app/src/main/java/com/apk/claw/android/v2` 范围内组织代码
- 是否遵守 `Destination/Route/Screen/ViewModel/UiState/Action` 结构
- 是否把状态、事件、渲染职责拆分正确
- 是否使用 `collectAsStateWithLifecycle()` 消费状态
- 是否避免在 UI 层直接解析 JSON
- 是否避免 DTO 直接进入 UI 层
- 是否避免 `Screen` 直接访问系统服务、全局单例、底层工具
- 是否复用主题 token、`Pt` 尺寸桥接和统一 inset 策略
- 是否给新页面补最小验证路径，确保旧 XML 页面不受影响

## 完成定义

### T1 完成定义

- `app` 模块已开启 Compose
- 已具备 Navigation Compose、Serialization、Lifecycle Compose 依赖
- 最小构建验证通过

### T2 完成定义

- 已建立 `ComposeBaseActivity`
- 已明确 `v2/core`、`v2/navigation`、`v2/integration`、`v2/feature` 目录规则
- 已确定单一系统栏策略

### T3 完成定义

- 已建立主题、颜色、排版、spacing、`Pt` 桥接
- 已确定 `Json` 统一配置
- 已确定 DTO 与 domain / UI model 映射边界

### T4 完成定义

- 已有可复用页面模板
- 已固定导航参数规则
- 已固定 integration 边界

### T5 完成定义

- 已抽出首页能力清单
- 已定义首页 integration 接口
- 已明确 `V2HomeActivity` 并存迁移路径
- 已定义入口切换与回滚时机

### T6 完成定义

- 已有 `ClawTopBar`、`ClawButton`、`ClawTextField`
- 已有最小可运行模板页
- 已验证新旧页面并存、状态栏正常、无重复 inset

## 状态更新时间线

- 2026-06-23：创建台账文件，初始化全部任务为 `pending`
- 2026-06-23：记录已确认决策：`V2HomeActivity` 并存迁移；`v2` 新接口优先采用 `kotlinx.serialization`，旧 `Gson` 暂时并存
- 2026-06-23：新增开发规范文档 `docs/v2_DEVELOPMENT_GUIDE.md`，作为 `v2` 页面与组件实现的强约束入口
- 2026-06-23：新增页面模板规范 `docs/v2_PAGE_TEMPLATE_GUIDE.md`，固定 `v2` 新页面的目录、命名、骨架和接入顺序
- 2026-06-24：启动 T7，新增 `v2` 登录页、假登录 integration、本地登录态和 `SplashActivity` 未登录分流实现。
- 2026-06-24：完成 T7 真实短信认证接入，补齐 `send/login/refresh/logout`、业务 API Base URL、结构化 session、启动恢复与 401 刷新基础设施，并通过相关单测。

## 后续执行要求

- 以后每完成一个 `v2` 任务，都必须同步更新本文件中的“总任务清单”和“状态更新时间线”
- 如果某次实现违反“最佳实践强约束”，必须先修正计划或得到用户确认，不能直接放行
- 若后续决定引入统一 `NavHost`、更严格的 code review 清单、Lint / Detekt / 自定义静态检查，也应继续追加到本文件，作为 `v2` 的长期治理规则
