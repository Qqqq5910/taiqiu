# Appium Inspector 使用指南

本文档记录如何使用 Appium Inspector 对 Android 设备进行 UI 元素检查，类似于浏览器的 DevTools/Inspect 功能。

---

## 环境信息

| 组件 | 版本 / 路径 |
|------|------------|
| Node.js | v24.x |
| Appium Server | v3.x (`npm install -g appium`) |
| UIAutomator2 Driver | v7.x (`appium driver install uiautomator2`) |
| Android SDK | `C:\android-sdk` |
| ADB | `C:\android-sdk\platform-tools\adb.exe` |
| 测试设备 ID | `e040c22b` |

---

## 环境变量（必须设置）

Appium 需要 `ANDROID_HOME` 和 `ANDROID_SDK_ROOT` 环境变量指向 Android SDK。

已通过以下命令**永久写入系统环境变量**：

```powershell
[System.Environment]::SetEnvironmentVariable("ANDROID_HOME", "C:\android-sdk", "Machine")
[System.Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", "C:\android-sdk", "Machine")
```

如果系统重启后变量丢失，重新执行以上命令即可。

---

## 启动步骤

### 第一步：确认手机已连接

```powershell
adb devices
# 应显示：e040c22b   device
```

### 第二步：启动 Appium 服务端

打开 PowerShell，执行：

```powershell
$env:ANDROID_HOME = "C:\android-sdk"
$env:ANDROID_SDK_ROOT = "C:\android-sdk"
Set-ExecutionPolicy -ExecutionPolicy RemoteSigned -Scope CurrentUser

appium --allow-cors
```

看到以下输出说明启动成功：

```
[Appium] Appium REST http interface listener started on http://0.0.0.0:4723
[Appium] Available drivers:
[Appium]   - uiautomator2@7.x.x (automationName 'UiAutomator2')
```

> **注意**：这个 PowerShell 窗口必须保持开启，关掉后服务端停止。

### 第三步：打开 Appium Inspector

配置左侧服务器信息：

| 字段 | 值 |
|------|----|
| Host | `127.0.0.1` |
| Port | `4723` |
| Path | `/` |
| SSL | 关闭 |

### 第四步：配置 Capabilities

在右侧 Capabilities 区域，切换到 **JSON Representation** 模式，粘贴：

```json
{
  "platformName": "Android",
  "appium:automationName": "UiAutomator2",
  "appium:deviceName": "e040c22b",
  "appium:noReset": true,
  "appium:skipServerInstallation": false,
  "appium:ensureWebviewsHavePages": true,
  "appium:nativeWebScreenshot": true,
  "appium:newCommandTimeout": 3600,
  "appium:connectHardwareKeyboard": true
}
```

### 第五步：点击 Start Session

等待约 10-20 秒（首次连接需要在手机上安装 UIAutomator2 服务），连接成功后进入检查界面。

---

## 使用界面说明

```
┌─────────────────────────────────────────────────────┐
│  左侧：手机实时截图                                   │
│  · 点击任意区域 → 高亮对应 UI 元素                    │
│  · 高亮元素的属性在右侧显示                           │
├─────────────────────────────────────────────────────┤
│  中间：XML 节点树                                     │
│  · 可展开/折叠层级                                    │
│  · 点击节点 → 左侧截图高亮对应区域                    │
├─────────────────────────────────────────────────────┤
│  右侧：选中节点的属性面板                             │
│  · bounds        坐标范围 [left,top][right,bottom]   │
│  · text          元素文本内容                         │
│  · content-desc  contentDescription（无障碍描述）     │
│  · resource-id   资源 ID（如 com.xx:id/button）       │
│  · class         View 类型（如 android.widget.TextView）│
│  · clickable     是否可点击                           │
│  · enabled       是否可用                             │
└─────────────────────────────────────────────────────┘
```

---

## 常用场景

### 查找特定元素的坐标

1. 在手机上打开目标页面（如抖音推荐流）
2. 点击截图中目标元素
3. 右侧查看 `bounds` 属性，如 `[0,2172][1080,2249]`
4. 坐标中心点 = `((0+1080)/2, (2172+2249)/2)` = `(540, 2210)`

### 查找关注按钮的 resource-id

1. 打开抖音视频页面，手按底部出现进度条
2. 在 Inspector 中刷新截图（点击右上角刷新按钮）
3. 点击进度条区域，右侧可看到 `resource-id: com.ss.android.ugc.aweme:id/4xg`、`class: android.widget.SeekBar`

### 判断节点是否在无障碍树中可见

某些元素（如抖音 Flutter 渲染的内容）在 Appium Inspector 中**不可见**（节点树里没有），但可以通过坐标 tap 交互。这与我们代码中 `get_screen_info` 的行为一致。

---

## 常见问题

### 问题1：`ANDROID_HOME not exported`

**原因**：Appium 启动时没有读取到环境变量。  
**解决**：在启动命令前手动设置：
```powershell
$env:ANDROID_HOME = "C:\android-sdk"
appium --allow-cors
```

### 问题2：`address already in use 0.0.0.0:4723`

**原因**：上次的 Appium 进程没有正常关闭，4723 端口被占用。  
**解决**：
```powershell
# 找到并杀掉占用 4723 端口的进程
$proc = netstat -ano | Select-String ":4723" | ForEach-Object { ($_ -split '\s+')[-1] } | Select-Object -First 1
Stop-Process -Id $proc -Force
```

### 问题3：Session 连接超时

**原因**：首次连接需要在手机上安装 UIAutomator2 APK，需要手机联网。  
**解决**：等待 30 秒，或在手机上手动允许安装提示。

### 问题4：截图是黑屏

**原因**：部分应用（如支付宝、银行 App）开启了截图保护。  
**解决**：改用 `appium:nativeWebScreenshot: false` 或直接用 `adb shell screencap`。

---

## 快捷操作

| 操作 | 方法 |
|------|------|
| 刷新截图 | Inspector 右上角 🔄 刷新按钮 |
| 搜索节点 | 节点树上方搜索框，支持 xpath、id、text |
| 点击设备元素 | Inspector 中点击截图，实际手机也会同步点击 |
| 截图保存 | 截图右上角保存图标 |

---

## 与项目代码的对应关系

| Appium Inspector 显示 | 项目代码 |
|----------------------|---------|
| `bounds` | `node.getBoundsInScreen(rect)` |
| `text` | `node.getText()` |
| `content-desc` | `node.getContentDescription()` |
| `resource-id` | `node.getViewIdResourceName()` |
| `clickable=true` | `node.isClickable()` |
| `class` | `node.getClassName()` |

`get_screen_info` 工具返回的节点树结构与 Appium Inspector 的节点树完全对应，但经过了 **80% overlap 剪枝**过滤（预加载的屏幕外内容不会出现）。
