# 手机游戏自动化 Agent 方案设计

## 1. 背景与目标

目标是让 Agent 操作 Android 手机，自动完成抖音小游戏的进入、游玩、失败重开和异常恢复，并录屏。

核心判断：抖音小游戏大多运行在 WebView、小游戏容器或 Canvas 内，Android 控件树通常看不到游戏内部元素，因此不能主要依赖 Accessibility 或 UI XML。主路线应采用视觉驱动。

推荐方案：

```text
AskUI 高层导航 + scrcpy/ADB 手机控制 + 本地视觉识别 + 游戏状态机/规则策略 + LLM/VLM 异常处理
```

一句话总结：

> 大模型负责“看懂页面和救场”，本地视觉与规则负责“实时打游戏”。

## 2. 总体架构

```mermaid
flowchart TD
    phone["Android 手机"] --> capture["画面采集"]
    capture --> vision["本地视觉识别"]
    vision --> state["游戏状态机"]
    state --> policy["实时游戏策略"]
    policy --> skill["技能执行"]
    skill --> input["坐标输入"]
    input --> phone

    askui["AskUI"] --> nav["高层导航和弹窗处理"]
    nav --> skill

    llm["LLM 或 VLM"] --> recovery["异常处理和策略选择"]
    recovery --> skill

    state --> recorder["日志与回放"]
    skill --> recorder
```

核心分工：

| 模块 | 职责 | 是否实时 |
| --- | --- | --- |
| AskUI | 启动抖音、进入小游戏、处理普通 UI、关闭弹窗、点击重开 | 否 |
| scrcpy/ADB | 画面采集、点击、滑动、返回、Home、启动 App | 部分实时 |
| 本地视觉 | 识别游戏状态、角色、障碍、按钮、失败页 | 是 |
| 游戏状态机 | 判断当前处于准备、游玩、失败、弹窗、未知等状态 | 是 |
| 规则/小模型策略 | 根据游戏状态决定跳跃、滑动、点击、重开等动作 | 是 |
| LLM/VLM | 处理未知页面、失败复盘、策略选择、异常恢复 | 否 |
| 日志与回放 | 保存截图、动作、状态转移、模型输出，方便调试 | 否 |

## 3. AskUI 的定位

[AskUI AndroidVisionAgent](https://docs.askui.com/01-tutorials/02-android-automation) 可以用，但不建议放进游戏实时主循环。

适合 AskUI：

- 连接 Android 设备或模拟器
- 启动抖音、返回 Home、按 Back
- 进入目标小游戏入口
- 点击开始游戏、再来一局、关闭弹窗
- 处理普通 Android UI 页面
- 生成 HTML 自动化报告，方便调试

不适合 AskUI：

- 每帧判断游戏画面
- 高频控制角色移动
- 实时躲避障碍
- 低延迟连续点击/滑动

推荐组合：

```mermaid
flowchart LR
    askui["AskUI"] --> nav["进游戏和救场"]
    nav --> loop["游戏主循环"]
    loop --> vision["本地视觉"]
    vision --> policy["规则或小模型"]
    policy --> input["坐标输入"]
    input --> loop
    loop --> askui
```

## 4. 技术选型

| 能力 | 推荐技术 | 说明 |
| --- | --- | --- |
| 高层 Android 自动化 | AskUI AndroidVisionAgent | 负责进入抖音、进入小游戏、弹窗和普通 UI |
| 低延迟画面流 | scrcpy H.264 stream | 适合游戏主循环获取连续画面 |
| 低延迟输入 | scrcpy control protocol | tap/swipe 延迟低，适合实时控制 |
| 兜底截图 | adb exec-out screencap | 稳定但慢，适合非实时页面 |
| 兜底输入 | adb shell input | 简单可靠，适合 MVP 或异常兜底 |
| 页面识别 | OCR、模板匹配、图像相似度 | 识别开始、重开、弹窗、结算页 |
| 游戏主体识别 | OpenCV、YOLO、轻量检测模型 | 识别角色、障碍、道具、安全区域 |
| 高层理解 | GPT-4o、Claude、Gemini、Qwen-VL、UI-TARS | 只做低频页面理解和异常处理 |

## 5. 核心模块设计

### 5.1 Device Controller

负责统一封装手机控制能力。

主要能力：

- 启动/停止画面采集
- 截图或获取最新视频帧
- tap、swipe、long press
- Back、Home、启动 App
- ADB 兜底输入

### 5.2 Vision Layer

负责从画面中提取状态。

主要识别对象：

- 当前页面状态：准备、游戏中、失败、弹窗、未知
- 游戏内元素：角色、障碍、道具、分数、倒计时
- 按钮类元素：开始、再来一局、关闭、领取、跳过

实现方式建议从简单到复杂：

```text
模板匹配/OCR/颜色检测 -> OpenCV 特征 -> 轻量目标检测模型 -> VLM 辅助判断
```

### 5.3 Game State Machine

负责把视觉识别结果转成稳定状态。

建议状态：

```text
UNKNOWN
GAME_READY
PLAYING
GAME_OVER
POPUP
RESTARTING
```

游戏中可细分：

```text
SAFE
OBSTACLE_NEAR
NEED_JUMP
NEED_SWIPE_LEFT
NEED_SWIPE_RIGHT
LOW_CONFIDENCE
```

### 5.4 Skill Executor

负责把高级动作转成具体坐标操作。

不要让模型直接输出裸坐标，应该输出技能名。

示例技能：

```text
tapStartButton
closePopup
restartGame
jump
swipeLeft
swipeRight
collectReward
wait
askHuman
```

### 5.5 LLM/VLM Supervisor

负责低频监督，不参与实时主循环。

触发场景：

- 状态为 UNKNOWN 持续过久
- 弹窗或页面变化无法识别
- 游戏长时间无进展
- 连续失败，需要调整策略
- 需要判断当前页面下一步动作

输出建议：

```json
{
  "screenState": "GAME_OVER",
  "nextSkill": "restartGame",
  "confidence": 0.91,
  "reason": "当前画面是失败结算页，可以点击再来一局"
}
```

### 5.6 Recorder

负责保存可回放数据。

需要记录：

- 截图或视频片段
- 当前状态
- 视觉识别结果
- 策略决策
- 执行动作
- LLM/VLM 输出
- 分数、存活时间、失败原因

## 6. MVP 落地流程

第一版只建议选一款小游戏，不做通用 Agent。

```mermaid
flowchart TD
    select["选定一款小游戏"] --> control["打通手机控制"]
    control --> enter["AskUI 进入小游戏"]
    enter --> state["识别准备/游玩/失败状态"]
    state --> policy["实现单游戏规则策略"]
    policy --> replay["记录日志和回放"]
    replay --> supervisor["接入 LLM/VLM 处理异常"]
    supervisor --> optimize["根据回放优化策略"]
```

阶段拆分：

| 阶段 | 目标 | 验收标准 |
| --- | --- | --- |
| 0. 选游戏 | 选择操作简单、可快速重开、成败明确的小游戏 | 明确游戏类型和操作方式 |
| 1. 控制闭环 | 能截图、点击、滑动、进入游戏 | 能自动进入游戏并点击开始 |
| 2. 状态识别 | 识别 GAME_READY、PLAYING、GAME_OVER、POPUP | 10 次中至少 8 次识别正确 |
| 3. 规则策略 | 实现一款游戏的基本自动游玩 | 能连续自动玩 10 局 |
| 4. 回放指标 | 保存截图、动作、状态、分数 | 能复盘失败原因 |
| 5. 异常处理 | 接入 LLM/VLM 处理 UNKNOWN 和弹窗 | 卡住时能恢复或请求人工 |

第一版运行流程：

```mermaid
flowchart TD
    start["AskUI 启动抖音"] --> enter["进入小游戏"]
    enter --> ready["点击开始"]
    ready --> loop["本地视觉游戏循环"]
    loop --> check["判断状态"]
    check -->|PLAYING| action["规则策略执行动作"]
    action --> loop
    check -->|GAME_OVER| restart["再来一局"]
    restart --> loop
    check -->|UNKNOWN| llm["LLM/VLM 判断"]
    llm --> loop
```

## 7. PC 侧与 Android 端侧选择

| 方案 | 优点 | 缺点 | 建议阶段 |
| --- | --- | --- | --- |
| PC 侧 + AskUI + ADB/scrcpy | 开发快、调试方便、模型/OpenCV 生态完整 | 需要连接电脑或 WiFi ADB | MVP/研发 |
| Android 端侧 | 可独立运行，更接近产品化 | 权限复杂、性能和兼容成本高 | 后期产品化 |

建议路线：

```text
先 PC 侧 MVP，跑通单游戏闭环；确认效果后，再决定是否端侧化。
```

## 8. 关键指标

| 指标 | 说明 |
| --- | --- |
| 状态识别准确率 | 当前画面状态是否判断正确 |
| 动作成功率 | 动作后是否达到预期状态 |
| 单局平均得分 | 策略效果 |
| 平均存活时长 | 实时策略稳定性 |
| 自动重开成功率 | 闭环完整性 |
| VLM 调用次数 | 成本控制 |
| UNKNOWN 次数 | 系统鲁棒性 |
| 卡死次数 | 异常恢复能力 |

## 9. 风险与规避

| 风险 | 影响 | 规避策略 |
| --- | --- | --- |
| Canvas 内元素不可见 | 控件树不可用 | 全部按视觉方案设计 |
| 游戏实时性要求高 | 大模型来不及响应 | 本地规则/小模型做主循环 |
| 弹窗/广告干扰 | 游戏中断 | AskUI + VLM 处理高层页面 |
| 坐标适配问题 | 不同分辨率失效 | 使用相对坐标和屏幕归一化 |
| 游戏版本变化 | 模板匹配失效 | 增加回放、监控和 VLM 兜底 |
| 成本过高 | 无法长期运行 | VLM 低频调用，只处理异常 |
| 平台风控 | 账号风险 | 控制频率、限制用途、人工确认 |

## 10. 推荐落地路线

```text
第 1 周：PC 侧 AskUI + ADB/scrcpy，跑通进入游戏和基本控制
第 2 周：状态识别 + 单游戏规则策略 + 自动重开
第 3 周：日志回放 + 指标统计 + 异常恢复
第 4 周：接入 LLM/VLM Supervisor，处理 UNKNOWN 和弹窗
第 5 周以后：优化视觉识别、小模型检测、多游戏泛化
```

最终形态：

```text
AskUI 负责进游戏和救场
scrcpy/ADB 负责手机输入输出
本地视觉和规则负责实时游玩
LLM/VLM 负责低频异常判断
日志回放负责持续优化
```
