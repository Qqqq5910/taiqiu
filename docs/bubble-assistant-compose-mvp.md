# Business Overlay Compose MVP

## 目标
在不改动现有服务层、权限链路和 MQTT / Channel 入口的前提下，为项目增加一个 **按需出现的独立业务悬浮窗测试版**。

这次实现不再依附常驻悬浮球，也不走 notification 语义，而是直接复用现有 overlay 能力，在收到业务消息时可以直接显示一个完整悬浮窗。

## 本次实现范围
- 保留现有 `FloatingCircleManager`，但这次测试版 **不依赖它触发展示**。
- 新增一个通过 `WindowManager + ComposeView` 展示的独立业务悬浮窗。
- 在 `HomeActivity` 新增测试按钮，点击后直接显示业务悬浮窗。
- 新增纯 Kotlin 布局计算测试，覆盖悬浮窗宽高和居中约束逻辑。

## 未改动部分
- `ForegroundService`
- `ChannelSetup`
- `TaskOrchestrator`
- MQTT 消息分发逻辑
- 无障碍服务
- 悬浮窗权限申请逻辑

## 新增文件
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayModels.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayBridge.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayStateReducer.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayComposable.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayManager.kt`
- `app/src/test/java/com/apk/claw/android/floating/assistant/AssistantOverlayStateReducerTest.kt`
- `app/src/main/java/com/apk/claw/android/floating/BusinessOverlayComposable.kt`
- `app/src/main/java/com/apk/claw/android/floating/BusinessOverlayManager.kt`
- `app/src/main/java/com/apk/claw/android/floating/BusinessOverlayPositioner.kt`
- `app/src/test/java/com/apk/claw/android/floating/BusinessOverlayPositionerTest.kt`

## 删除文件
- `app/src/main/java/com/apk/claw/android/floating/BubbleMessagePopupManager.kt`
- `app/src/main/java/com/apk/claw/android/floating/BubbleMessagePopupComposable.kt`
- `app/src/main/java/com/apk/claw/android/floating/BubbleOverlayPositioner.kt`
- `app/src/test/java/com/apk/claw/android/floating/BubbleOverlayPositionerTest.kt`

## 修改文件
- `app/src/main/java/com/apk/claw/android/ui/home/HomeActivity.kt`
- `app/src/main/res/layout/activity_home.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values-zh/strings.xml`
- `app/src/main/res/values-ja/strings.xml`

## 设计说明
### 1. UI 用 Compose，宿主仍是系统 overlay
这次没有改服务层，也没有重写 overlay 基础设施。
独立业务悬浮窗仍然基于：
- overlay 权限
- `WindowManager`
- `ComposeView.setContent { ... }`

Compose 只负责画业务窗内容。

### 1.1 单 window 状态层已经拆分
新增 `assistant` 子包中的三层结构：
- `AssistantOverlayModels`：描述 UI 状态与交互策略
- `AssistantOverlayStateReducer`：只做状态流转，不碰 WindowManager
- `AssistantOverlayManager`：只负责宿主、渲染和测试入口

当前仍是测试骨架，后续真实 MQTT / agent 接入点只保留伪代码占位，不接业务链路。

### 2. 独立业务悬浮窗形态
这次改成了真正的“按需出现业务窗”：
- 平时不显示
- 点击按钮时直接出现
- 不需要先出现悬浮球
- 支持主操作、次操作、关闭按钮
- 自动超时消失

### 3. 布局策略
`BusinessOverlayPositioner` 负责：
- 宽度在屏幕内居中
- 超出最大可用宽度时自动收缩
- 高度超出可用区域时自动裁到安全范围内
- 顶部保留固定安全边距

## 测试入口
首页按钮：
- 文案：`测试业务悬浮窗`
- 行为：
  - 无悬浮窗权限时提示并引导申请
  - 有权限时直接显示独立业务悬浮窗

## 已验证内容
执行命令：

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.apk.claw.android.floating.BusinessOverlayPositionerTest"
```

结果：通过。

## 后续接入 MQTT 的建议
下一步如果接真实业务消息，推荐直接挂到：
- `ChannelSetup.onMessageReceived(...)`

让流程变成：
1. MQTT / Channel 收到业务消息
2. 调用 `BusinessOverlayManager.show(...)`
3. 用户点击处理 / 打开应用 / 关闭
4. 悬浮窗 dismiss

## 后续增强方向
- 支持不同业务类型的布局模板
- 支持多消息覆盖 / 排队策略
- 支持不同按钮动作映射
- 支持从 payload 动态组装标题、副标题、按钮文案
- 支持埋点记录展示 / 点击 / 关闭行为
- 把 `assistant` 子包的状态 reducer 接到 MQTT / agent 入口
