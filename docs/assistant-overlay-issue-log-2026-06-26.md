# Assistant Overlay 问题记录（2026-06-26）

## 背景

本轮验证使用两种入口反复测试：

1. 设置页中的 `test Assistant happy path` 按钮
2. 直接点击悬浮球

用户反馈：当前版本在这两个入口下，悬浮球跳动 / 大弹窗溢出问题“没有任何改善”；同时当弹窗出现时，手机无法接受到底层应用的任何手势，期望透明区域的触摸能够透传，不干扰用户操作。

---

## 问题一：悬浮球跳动与大弹窗溢出“无明显改善”

### 用户稳定复现路径

- 进入设置页
- 点击 `test Assistant happy path`
- 或直接点击悬浮球展开面板
- 观察以下现象：
  - 闲置态面板出现/隐藏时，悬浮球仍然跳动
  - happy path 大卡片出现/隐藏时，体验上没有明显改善
  - 大弹窗仍可能超出屏幕
  - 悬浮球越靠近屏幕底部，跳动体感越明显

### 现象归纳

1. **进入展开态前后，悬浮球存在坐标不连续**
2. **展开态中 bubble / panel 的最终位置并非一次性稳定下来，而是可能发生二次修正**
3. **大弹窗是否滚动、bubble 是否上移，依赖多轮测量与多次布局决策**
4. **当前版本虽然切成了“展开时全屏、小球时小画布”的模型，但用户体感仍未改善，说明实现仍未达到“视觉上位置连续”**

### 已确认的技术事实

#### 1. 当前宿主 window 模型

- `BubbleOnly`：window 只包住 bubble
- `PanelExpanded`：window 切成全屏

对应代码位于：
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayWindowLayout.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayManager.kt`

#### 2. 之前问题的关键根因

在历史修复中，存在以下多套“位置真值”并存的问题：

- manager 侧过渡前的预判位置
- compose 中第一次自然测量后的布局位置
- compose 中约束后二次测量后的最终布局位置

这些位置不完全一致时，就会出现：

- 切全屏前先偷偷移动 bubble
- 切全屏后 panel 再把 bubble 改一次
- 收起时又回到另一套 clamp 位置

最终表现为用户看到的“跳动”。

#### 3. 本轮已做的方向调整

本轮已将模型切换为：

- 进入展开态时，不再在切全屏前预先移动 bubble
- 先切到全屏画布
- bubble 先保持原屏幕坐标
- 再由展开态中的 panel 布局把 bubble 向上顶开
- 收起时保留当前屏幕坐标，再缩回 bubble 小画布

### 为什么用户仍然认为“没有任何改善”

目前判断：

- 当前实现虽然切换到了更合理的“全屏画布”模型，但**展开态内部的最终布局时序和动画同步仍不够稳定**
- 用户实际测试入口覆盖了闲置态、happy path、卡片切换、收起路径等多种场景，而这些场景对 bubble 回位、panel 退场、内容真实高度的依赖不同
- 因此虽然架构方向更接近正确模型，但尚未达到“视觉上完全连续”的目标

### 当前结论

问题一尚未彻底解决。

更准确地说：

- **架构方向已修正到更合理的模型**
- **但用户验收标准是“体验明显改善”，当前版本尚未达到该标准**

后续需要继续围绕以下点收敛：

1. 全屏画布切换瞬间 bubble 的视觉连续性
2. panel 出现 / 消失时 bubble 动画与布局的同步
3. 大卡片极限高度下的滚动兜底与 bubble 上移策略
4. 不同入口（设置页 happy path / 点击 bubble）是否走到同一条布局链路

---

## 问题二：弹窗出现后，透明区域无法透传手势

### 用户期望

当面板出现时：

- panel 和 bubble 仍可交互
- 但透明区域不要阻断底层 App（如抖音）的手势
- 用户可以继续在透明区域点击、滑动、操作底层页面

### 当前现象

- 只要 overlay 进入展开态
- 手机就“无法接受到任何手势”
- 说明全屏 overlay window 正在吞掉整个屏幕区域的触摸

### 已确认的技术根因

#### 1. 当前展开态宿主 window 是全屏

`PanelExpanded` 下，overlay host bounds 为整屏。

#### 2. 仅靠 `FLAG_NOT_TOUCH_MODAL` 不足以实现透明区透传

当前 `WindowManager.LayoutParams` 已配置：

- `FLAG_NOT_FOCUSABLE`
- `FLAG_NOT_TOUCH_MODAL`

但这只保证：

- overlay 不抢焦点
- **窗口外部**的触摸可透传

问题在于当前 window 本身是全屏：

- 对系统而言，整个屏幕都在 window 内部
- 所以透明区域的触摸仍然先落到 overlay window
- 这就是为什么用户仍感知为“全屏手势都被挡住了”

#### 3. 当前代码还可能叠加了全屏 scrim 拦截

在 `AssistantOverlayComposable.kt` 中：

- 当 `dismissPolicy.outsideTap == DISMISS` 时
- 会创建一个 `fillMaxSize().clickable { onOutsideTap() }` 的全屏 scrim

这会显式拦截全屏触摸。

即使没有 scrim，只要 window 仍是全屏且 touchable region 未裁剪，透明区域也不会自然透传到底层应用。

### 当前结论

问题二的真正根因不是“少一个 flag”，而是：

> **全屏 overlay window 没有定义“只有 bubble + panel 区域可触摸”，因此透明区域依然属于 overlay 的触摸范围。**

### 明确的修复方向

需要把展开态的 touchable area 从“整屏”裁剪为“bubble + panel 的联合区域”。

目标行为：

- bubble 区域：可触摸
- panel 区域：可触摸
- 透明区域：不触摸 overlay，直接透传到底层 App

### 实现方向（待落地）

优先方案：

1. 保持展开态视觉上仍是全屏画布
2. 通过 Android 的 touchable region 机制，只把 bubble / panel 的 bounding boxes 注册为可触摸区域
3. 透明区域自动透传到底层应用
4. 同时移除或绕开全屏 scrim 拦截逻辑

备注：

- 这类方案不能只靠 Compose 的 `clickable` 或 `pointerInput`
- 需要在 window / view root 级别定义可触摸区域
- 已确认 Android 存在基于 `OnComputeInternalInsetsListener` / touchable region 的实现路径

---

## 当前优先级建议

1. **先修复问题二：透明区域手势透传**
   - 这是用户当前更阻塞的问题
   - 会直接影响真实业务场景中的可用性

2. 再继续迭代问题一：跳动与大弹窗体验
   - 当前已进入更合理的架构方向
   - 但仍需进一步调优，才能达到用户验收标准

---

## 关联文件

- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayManager.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayComposable.kt`
- `app/src/main/java/com/apk/claw/android/floating/assistant/AssistantOverlayWindowLayout.kt`
- `app/src/main/java/com/apk/claw/android/assistant/sync/AssistantHappyPathOverlayPresenter.kt`
- `app/src/main/java/com/apk/claw/android/assistant/sync/AssistantProjectionMappers.kt`
- `app/src/test/java/com/apk/claw/android/floating/assistant/AssistantOverlayWindowLayoutTest.kt`
