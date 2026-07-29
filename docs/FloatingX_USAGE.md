# FloatingX 使用说明

本文档记录本项目接入 FloatingX 时必须优先参考的源码事实和使用约束。以后修改悬浮窗定位、吸附、偏移、拖拽或展示方式前，先阅读本文档，再决定是否需要自定义实现。

## 版本与源码依据

项目依赖版本来自 `gradle/libs.versions.toml`：

```toml
floatingx = "2.3.7"
floatingx = { module = "io.github.petterpx:floatingx", version.ref = "floatingx" }
floatingx-compose = { module = "io.github.petterpx:floatingx-compose", version.ref = "floatingx" }
```

本次阅读的源码位置：

- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/assist/FxGravity.kt`
- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/assist/helper/FxBasisHelper.kt`
- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/view/helper/FxViewLocationHelper.kt`
- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/listener/control/IFxControl.kt`
- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/listener/control/IFxConfigControl.kt`
- `/Users/wenhua.lin/Downloads/FloatingX-main/floatingx/src/main/java/com/petterp/floatingx/imp/FxBasicConfigProvider.kt`

## 项目当前接入点

当前项目的 FloatingX 接入主要在：

- `app/src/main/java/com/apk/claw/android/floating/floatingx/FloatingXOverlayManager.kt`
- `app/src/main/java/com/apk/claw/android/floating/floatingx/FloatingXOverlayLayoutPolicy.kt`
- `app/src/main/java/com/apk/claw/android/floating/ui/FloatingOverlayContent.kt`

`FloatingXOverlayManager` 负责 install、show、dismiss、ComposeView 内容、拖拽监听、窗口尺寸同步和结果回传。`FloatingXOverlayLayoutPolicy` 是项目侧自定义 layout policy，只有在 FloatingX 自带参数不能表达需求时才应该扩展。

## 初始化 API

典型 system + compose 接入方式如下：

```kotlin
FloatingX.install {
    setContext(application)
    setTag("floating_overlay_tool")
    setLayoutView(composeView)
    setManagerParams(
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    setScopeType(FxScopeType.SYSTEM)
    enableComposeSupport()
    setDisplayMode(FxDisplayMode.Normal)
    setEnableAnimation(false)
    setEnableEdgeAdsorption(true)
    setEnableEdgeRebound(false)
    setEdgeOffset(edgeOffsetPx)
    setGravity(FxGravity.LEFT_OR_TOP)
    setXY(defaultX, defaultY)
}.show()
```

源码示例里也有 Compose system 浮窗用法：

```kotlin
FloatingX.install {
    setContext(context)
    setTag("compose")
    enableComposeSupport()
    setScopeType(FxScopeType.SYSTEM)
    setGravity(FxGravity.RIGHT_OR_BOTTOM)
    setOffsetXY(10f, 10f)
    setEdgeOffset(20f)
    setEnableEdgeAdsorption(true)
}.show()
```

## 定位优先级

`FxViewLocationHelper.onInit()` 中初始化位置的优先级为：

1. 如果启用位置存储并且存在历史坐标，使用历史坐标。
2. 否则如果配置了 `setX`、`setY` 或 `setXY`，使用显式坐标。
3. 否则使用 `setGravity(...)` + `setOffsetXY(...)` 计算默认位置。

源码逻辑等价于：

```kotlin
val (defaultX, defaultY) = if (hasHistory) {
    getHistoryXY()
} else if (config.hasDefaultXY) {
    config.defaultX to config.defaultY
} else {
    getDefaultXY(parentW, parentH, viewW, viewH)
}
```

因此：

- 如果你调用了 `setXY(...)`，`setGravity(...) + setOffsetXY(...)` 的默认定位不会生效。
- 如果启用了位置存储并已有历史坐标，`gravity` 和自定义初始坐标也会被历史坐标覆盖。
- 需要依赖 `gravity + offset` 的场景，不要同时设置 `setXY(...)`。

## `FxGravity` 可用值

`FxGravity` 至少需要横向和纵向两个方向才能确定位置。当前源码中的枚举包括：

```kotlin
enum class FxGravity(val value: Int, val scope: Int) {
    DEFAULT,
    LEFT_OR_TOP,
    LEFT_OR_CENTER,
    LEFT_OR_BOTTOM,
    RIGHT_OR_TOP,
    RIGHT_OR_CENTER,
    RIGHT_OR_BOTTOM,
    CENTER,
    TOP_OR_CENTER,
    BOTTOM_OR_CENTER,
}
```

常用场景：

- 左上：`FxGravity.LEFT_OR_TOP`
- 右上：`FxGravity.RIGHT_OR_TOP`
- 左下：`FxGravity.LEFT_OR_BOTTOM`
- 右下：`FxGravity.RIGHT_OR_BOTTOM`
- 底部水平居中：`FxGravity.BOTTOM_OR_CENTER`
- 居中：`FxGravity.CENTER`

## `setGravity` + `setOffsetXY` 规则

`FxBasisHelper.Builder.setOffsetXY` 的源码注释明确说明：

```kotlin
/**
 * 调用此方法,将忽视传递的(x,y)。 浮窗的坐标将根据 传递进来的 [gravity] + 此方法传入的偏移量
 * 计算，而非直接坐标。
 */
fun setOffsetXY(x: Float, y: Float): T
```

`FxViewLocationHelper.getDefaultXY()` 中 bottom gravity 的计算规则：

```kotlin
FxGravity.LEFT_OR_BOTTOM -> 0f to height - viewH - b
FxGravity.RIGHT_OR_BOTTOM -> width - viewW - r to height - viewH - b
FxGravity.BOTTOM_OR_CENTER -> (width - viewW).shr(2) to height - viewH - b
```

随后统一叠加 offset：

```kotlin
private val Pair<Float, Float>.safeLocationXY: Pair<Float, Float>
    get() = first + config.offsetX to second + config.offsetY
```

结论：

- `setOffsetXY(x, y)` 是在 `gravity` 算出的默认坐标基础上加偏移。
- 对 bottom gravity 来说，默认 y 已经是底部贴边位置。
- 如果要“距离底部 100dp”，需要让浮窗在 bottom gravity 基础上向上移动，因此 `offsetY` 应该是负数。

## 底部 100 定位推荐写法

如果需求是“发布提醒弹窗距离屏幕底部 100dp”，优先使用 FloatingX 自带定位参数，不要在项目里手算 `hostY`。

底部居中：

```kotlin
setGravity(FxGravity.BOTTOM_OR_CENTER)
setOffsetXY(0f, -dpToPx(application, 100).toFloat())
```

右下角并向上 100dp：

```kotlin
setGravity(FxGravity.RIGHT_OR_BOTTOM)
setOffsetXY(0f, -dpToPx(application, 100).toFloat())
```

注意：如果同一个 install 配置中同时调用了 `setXY(...)`，初始化会优先使用 `setXY(...)`，上述 `gravity + offset` 不会作为默认定位生效。因此要使用底部定位，就不要同时设置 `setXY(...)`，或者需要为该场景设计单独的 install/rebuild 策略。

## `setBorderMargin` / `setEdgeOffset` 的区别

FloatingX 有两类容易混淆的偏移：

- `setOffsetXY(x, y)`：基于 `gravity` 的默认定位偏移，仅用于默认位置计算。
- `setBorderMargin(t, l, b, r)` / `setBottomBorderMargin(b)`：设置可移动范围相对父 view 的边界偏移。
- `setEdgeOffset(edgeOffset)`：设置吸附边缘偏移，会影响 `moveToEdge()`。

源码中 move boundary 会叠加 `fxBorderMargin` 和 `edgeOffset`：

```kotlin
moveBoundary.copy(moveIngBoundary).apply {
    minW += fxBorderMargin.l + edgeOffset
    maxW -= fxBorderMargin.r + edgeOffset
    minH += fxBorderMargin.t + edgeOffset
    maxH -= fxBorderMargin.b + edgeOffset
}
```

因此：

- 想表达“初始位置距离底部 100dp”：用 `setGravity(...) + setOffsetXY(...)`。
- 想表达“拖拽/吸附时不能贴边，底部保留 100dp 安全区”：用 `setBottomBorderMargin(100dp)` 或 `setBorderMargin(...)`。
- 想表达“所有边吸附时都离边缘一段距离”：用 `setEdgeOffset(...)`。

## 运行时动态配置限制

`IFxControl` 支持运行时移动：

```kotlin
fun move(x: Float, y: Float)
fun move(x: Float, y: Float, useAnimation: Boolean)
fun moveByVector(x: Float, y: Float)
fun updateConfig(obj: IFxConfigControl.() -> Unit)
```

`IFxConfigControl` 支持运行时更新：

```kotlin
fun setBorderMargin(t: Float, l: Float, b: Float, r: Float)
fun setEdgeAdsorbDirection(direction: FxAdsorbDirection)
fun setEdgeOffset(edgeOffset: Float)
fun setEnableEdgeAdsorption(isEnable: Boolean)
fun setEnableEdgeRebound(isEnable: Boolean)
fun setDisplayMode(mode: FxDisplayMode)
```

但 `IFxConfigControl` 不暴露：

- `setGravity(...)`
- `setOffsetXY(...)`
- `setXY(...)`

这些属于 install/build 阶段参数。运行中要切换到另一套 gravity/offset 定位时，应优先考虑：

1. 取消并重新 install 一套新配置；或
2. 在 manager 里做状态化安装策略，针对不同业务场景安装不同 FloatingX 默认定位；或
3. 只有临时移动/拖拽恢复才使用 `move(...)`。

不要为了表达一个 FloatingX 已支持的默认定位需求，长期维护一套项目内屏幕坐标计算。

## 什么时候用 `move(...)`

`move(x, y, useAnimation)` 是直接移动浮窗到指定坐标，源码说明它会处理越界问题。

适用场景：

- 用户拖拽后保存当前位置。
- 展开/收起时根据当前拖拽位置做临时修正。
- 第三方库没有对应声明式参数时的兜底移动。

不适用场景：

- “左上/右下/底部居中/距离底部 N dp”等可由 `FxGravity` 和 `setOffsetXY` 表达的默认定位。
- 可由 `setBorderMargin` / `setEdgeOffset` 表达的边界或吸附距离。

## 本项目实施前检查清单

改悬浮窗定位前，必须先回答：

1. 需求是默认位置，还是运行时临时移动？
2. 能否用 `FxGravity` 表达锚点？
3. 能否用 `setOffsetXY` 表达相对锚点偏移？
4. 能否用 `setBorderMargin` 或 `setEdgeOffset` 表达边界/吸附安全距离？
5. 当前代码是否设置了 `setXY(...)` 或历史位置存储，导致 `gravity + offset` 不生效？
6. 如果必须自定义 layout policy，原因是什么？是否已在计划/代码评审中说明？

默认决策：

- 能用 FloatingX 自带参数实现，就不要新增或扩大 `FloatingXOverlayLayoutPolicy`。
- 只有 FloatingX 自带参数无法表达时，才允许项目内自定义坐标计算。
- 对“距离底部 100dp”的发布提醒弹窗，应使用 `FxGravity` + `setOffsetXY`，而不是 `bottomClearanceDp` 或手算 `hostY`。

## 当前发布提醒改造提示

当前发布提醒业务状态在 `PublishTaskOverlayPresenter` 中设置过底部相关字段。后续改造时应将“底部 100dp”表达为 FloatingX 安装/重建参数：

```kotlin
setGravity(FxGravity.BOTTOM_OR_CENTER)
setOffsetXY(0f, -dpToPx(application, 100).toFloat())
```

如果同一个 FloatingX 实例已经通过 `setXY(savedX, savedY)` 运行，则需要调整安装策略，避免 `setXY` 覆盖 `gravity + offset` 的默认定位。