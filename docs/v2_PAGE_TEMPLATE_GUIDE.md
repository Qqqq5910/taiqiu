# v2 页面模板规范

> 目的：把 `v2` 新页面的目录、文件名、最小骨架、职责边界、接入步骤固定下来，后续新增页面直接按模板实现，减少自由发挥。

## 适用范围

适用于所有新增 `v2` 页面，包括：

- 设置类页面
- 表单类页面
- 配置类页面
- 首页及其子页面
- 后续需要接入统一导航的业务页面

## 标准目录结构

以 `sample` 页面为例：

- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleActivity.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleDestination.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleRoute.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleScreen.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleViewModel.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleUiState.kt`
- `app/src/main/java/com/apk/claw/android/v2/feature/sample/SampleAction.kt`

如果页面依赖现有系统能力，再补：

- `app/src/main/java/com/apk/claw/android/v2/integration/sample/SampleIntegration.kt`
- `app/src/main/java/com/apk/claw/android/v2/integration/sample/SampleMapper.kt`
- `app/src/main/java/com/apk/claw/android/v2/integration/sample/model/NetworkSampleDto.kt`

## 命名规范

### 页面文件名

- 页面名统一使用业务语义前缀：`Home`、`Settings`、`ChannelConfig`、`Sample`
- 同一 feature 下所有文件前缀保持一致
- 不使用 `NewPage`、`TestPage`、`ComposePage` 这类弱语义命名

### 页面类命名

- `SampleActivity`
- `SampleDestination`
- `SampleRoute`
- `SampleScreen`
- `SampleViewModel`
- `SampleUiState`
- `SampleAction`

### 状态与事件命名

- `UiState` 用名词或状态短语
- `Action` 用用户动作语义
- 避免 `onClick1`、`data2`、`stateTmp` 这种弱命名

## 每个文件的最小职责

### `XxxActivity.kt`

只负责：

- 作为页面宿主
- 调用 `ComposeBaseActivity`
- 承载 `setContent`
- 接入单页入口或局部导航入口

不负责：

- 页面业务逻辑
- 状态拼装
- 系统服务直调

### `XxxDestination.kt`

只负责：

- 定义类型安全导航 destination
- 承载轻量导航参数

推荐形式：

- 无参页面：`@Serializable object XxxDestination`
- 有参页面：`@Serializable data class XxxDestination(val id: String)`

不负责：

- UI 渲染
- DTO 定义
- 业务逻辑

### `XxxRoute.kt`

只负责：

- 从 `ViewModel` 读取 `uiState`
- 使用 `collectAsStateWithLifecycle()`
- 连接 `Screen`
- 处理轻量导航参数

不负责：

- 复杂业务逻辑
- 原始 JSON 解析
- 页面样式细节实现

### `XxxScreen.kt`

只负责：

- 渲染 `uiState`
- 暴露事件回调入口
- 组合通用组件，如 `ClawTopBar`、`ClawButton`

不负责：

- 调接口
- 调服务
- 调全局单例
- 导航参数解析
- JSON 解析

### `XxxViewModel.kt`

只负责：

- 管理 `uiState`
- 处理 `Action`
- 调用 `integration` / repository / use case
- 管理加载、成功、失败状态

不负责：

- Compose UI 渲染
- DTO 直接透出给 UI
- 直接散落系统服务调用

### `XxxUiState.kt`

只负责：

- 描述页面完整状态
- 给 `Screen` 提供稳定渲染输入

建议包含：

- `isLoading`
- `errorMessage`
- 页面核心展示字段
- 控件可用性状态

### `XxxAction.kt`

只负责：

- 描述用户动作

典型动作包括：

- `ClickBack`
- `ClickRetry`
- `ClickSubmit`
- `InputKeyword`
- `Refresh`

## 最小模板骨架要求

每个新页面至少要具备以下骨架能力：

- 宿主 `Activity`
- `@Serializable` destination
- `Route`
- `Screen`
- `ViewModel`
- `UiState`
- `Action`
- 顶栏
- 正文区域
- 至少一个事件入口
- 正确的顶部 inset 处理
- 正确的主题包裹

## 标准接入顺序

新增 `v2` 页面时，按下面顺序执行：

1. 在 `v2/feature/<feature>` 下建立标准文件
2. 写 `Destination`
3. 写 `UiState`
4. 写 `Action`
5. 写静态 `Screen`
6. 写 `ViewModel`
7. 写 `Route`
8. 如有系统交互，补 `v2/integration/<feature>`
9. 如有网络请求，补 DTO、mapper、integration
10. 接到 `Activity` 或 `NavHost`
11. 更新 `docs/v2_TASK_TRACKER.md`

## 集成现有系统时的模板规则

如果页面要调用现有能力，必须先问自己下面几个问题：

- 这个能力是否应该放到 `integration`？
- 这个调用是否可以被 `ViewModel` 间接消费？
- 这个结果是否需要先转成页面自己的 `UiState`？

### 允许的调用路径

- `Screen -> onAction(...) -> ViewModel -> integration -> existing system`
- `Activity -> Route -> ViewModel -> integration`

### 禁止的调用路径

- `Screen -> appViewModel`
- `Screen -> TaskOrchestrator`
- `Screen -> ToolRegistry`
- `Screen -> ForegroundService`
- `Screen -> Settings API`

## 网络接入时的模板规则

如果页面需要网络数据，默认模板必须增加以下层次：

- `NetworkXxxDto`
- `XxxMapper`
- `XxxIntegration`
- `XxxUiState`

标准流转：

- `RequestModel -> RetrofitService -> ResponseDto -> Mapper -> UiModel/DomainModel -> UiState`

禁止行为：

- `ViewModel` 直接拿 Retrofit 原始响应拼 UI
- `Screen` 直接读取 DTO 字段
- 在 `Route` / `ViewModel` 手动拆 JSON 字符串

## 页面完成前的最小检查

一个新页面至少要满足：

- 能启动
- 能正确显示顶栏和基础内容
- 能正确消费 `uiState`
- 能正确响应至少一个 `Action`
- 不破坏旧 XML 页面
- 没有重复 inset
- 没有绕过 `integration`
- 没有 DTO 直接进 UI

## 常见错误清单

以下都是后续实现中要重点避免的错误：

- 把 `Screen`、`Route`、`ViewModel` 混写在一个文件
- `Screen` 里直接调用系统 API 或全局单例
- 导航参数里塞复杂对象
- 没有建立 `UiState`，直接把多个零散字段传给 `Screen`
- DTO 直接透到 UI
- 页面用了 Compose 默认主题，没有接现有 token
- 页面单独写一套尺寸规则，没有走 `Pt`
- Activity 和 Compose 双重消费顶部 inset

## 模板升级建议

如果后续 `v2` 页面数量增多，建议继续把这份模板规范升级成：

- 真正的代码脚手架模板
- PR checklist
- 自定义静态检查规则
- `v2/navigation` 的统一注册规范
- `v2/integration` 的命名与分包模板
