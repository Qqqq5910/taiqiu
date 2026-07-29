# ApkClaw 编译文档

> 本文档记录在 Windows 环境下从零开始搭建编译环境并构建 APK 的完整步骤。
> 
> 编写时间：2026-03-24  
> 编译机器：Windows 10 (26100) x64  
> 项目路径：`E:\work\ApkClaw`

---

## 目录

1. [环境要求](#1-环境要求)
2. [已安装工具路径](#2-已安装工具路径)
3. [首次环境搭建步骤](#3-首次环境搭建步骤)
4. [项目配置文件说明](#4-项目配置文件说明)
5. [编译命令](#5-编译命令)
6. [APK 输出位置](#6-apk-输出位置)
7. [依赖库版本](#7-依赖库版本)
8. [常见问题](#8-常见问题)

---

## 1. 环境要求

| 工具 | 最低版本 | 推荐版本 | 说明 |
|------|---------|---------|------|
| JDK | 17 | 17.0.18+ | 必须是 JDK 17，不兼容 JDK 8/11/21 |
| Android SDK | - | Platform 36 | compileSdk = 36，minSdk = 28 |
| Android Build-Tools | 35.0.0+ | 36.0.0 | AGP 9.1.0 需要 |
| Gradle | 9.3.1 | 9.3.1 | 由 Gradle Wrapper 自动下载 |
| Android Gradle Plugin | 9.1.0 | 9.1.0 | 在 libs.versions.toml 中定义 |
| Git | 任意 | - | 用于获取版本号嵌入 BuildConfig |
| 内存 | 4GB+ | 8GB+ | Gradle Daemon 默认分配 4096m |

---

## 2. 已安装工具路径

### JDK 17

```
安装路径：C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot
JAVA_HOME：C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot
java.exe：C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot\bin\java.exe
版本：OpenJDK 17.0.18 (Microsoft Build of OpenJDK with HotSpot)
安装方式：winget install Microsoft.OpenJDK.17
```

### Android SDK

```
SDK 根目录：C:\android-sdk
sdk.dir 配置：C:\android-sdk（写入 local.properties）

子目录结构：
C:\android-sdk\
├── cmdline-tools\
│   └── latest\          # SDK 命令行工具（sdkmanager、avdmanager 等）
│       └── bin\
│           └── sdkmanager.bat
├── platform-tools\      # adb、fastboot 等
├── platforms\
│   ├── android-36\      # Android 14 API 36
│   └── android-36.1\    # Android 14 API 36.1
├── build-tools\
│   ├── 35.0.0\
│   └── 36.0.0\
└── licenses\            # 已接受的许可证
```

### Gradle Wrapper 缓存

```
Gradle 发行版缓存：C:\Users\Administrator\.gradle\wrapper\dists\gradle-9.3.1-all\
Gradle 本地缓存（依赖库）：C:\Users\Administrator\.gradle\caches\
```

---

## 3. 首次环境搭建步骤

### 3.1 安装 JDK 17

**方式一：winget（推荐，需联网）**

```powershell
winget install Microsoft.OpenJDK.17 --accept-source-agreements --accept-package-agreements
```

安装完成后验证：

```powershell
# 设置 JAVA_HOME（当前 PowerShell 会话）
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
java -version
# 预期输出：openjdk version "17.0.18" 2026-01-20 LTS
```

**方式二：手动安装**

从 [Microsoft OpenJDK](https://learn.microsoft.com/zh-cn/java/openjdk/download) 下载 Windows x64 MSI 安装包，安装后设置系统环境变量 `JAVA_HOME`。

---

### 3.2 安装 Android SDK 命令行工具

**步骤 1：创建 SDK 目录**

```powershell
New-Item -ItemType Directory -Force -Path "C:\android-sdk\cmdline-tools"
```

**步骤 2：下载命令行工具**

```powershell
# 使用 curl 下载（约 146MB）
curl -o C:\android-sdk\cmdtools.zip `
  https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip
```

> 注意：国内网络直接访问 Google 服务器可能较慢，建议使用代理或寻找镜像源。

**步骤 3：解压到正确目录**

```powershell
# 解压
Expand-Archive -Path "C:\android-sdk\cmdtools.zip" `
  -DestinationPath "C:\android-sdk\cmdline-tools-tmp" -Force

# 移动到标准路径（必须是 latest 子目录，sdkmanager 强制要求此结构）
Move-Item "C:\android-sdk\cmdline-tools-tmp\cmdline-tools" `
  "C:\android-sdk\cmdline-tools\latest" -Force

# 清理临时目录
Remove-Item "C:\android-sdk\cmdline-tools-tmp" -Recurse -Force
```

---

### 3.3 接受 SDK 许可证

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# 接受所有许可证（连续输入多个 y）
$yes = "y`ny`ny`ny`ny`ny`ny`ny`ny`ny`n"
$yes | cmd /c "C:\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat --sdk_root=C:\android-sdk --licenses"
# 预期末尾输出：All SDK package licenses accepted
```

---

### 3.4 安装 SDK 组件

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# 安装 platform-tools、Android 36 平台、Build-Tools 35（Gradle 构建时会自动补充安装 36）
cmd /c "C:\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat --sdk_root=C:\android-sdk `"platform-tools`" `"platforms;android-36`" `"build-tools;35.0.0`""
```

> 说明：Gradle 构建时会根据 compileSdk 版本自动从 SDK Manager 下载缺失的 Build-Tools 36.0.0 和 Platform 36.1，无需手动安装。

---

### 3.5 配置 local.properties

在项目根目录创建/编辑 `local.properties` 文件：

```properties
# Windows 路径中反斜杠需要转义
sdk.dir=C\:\\android-sdk
```

> 注意：`local.properties` 已加入 `.gitignore`，不会提交到版本库，每台机器需单独配置。

---

### 3.6 验证环境

```powershell
# 在项目根目录执行
cd E:\work\ApkClaw

$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

.\gradlew.bat --version
# 预期输出：Gradle 9.3.1
```

---

## 4. 项目配置文件说明

### local.properties（本地配置，不提交 Git）

```
文件路径：E:\work\ApkClaw\local.properties
```

```properties
sdk.dir=C\:\\android-sdk
```

### gradle.properties（全局 Gradle 配置）

```
文件路径：E:\work\ApkClaw\gradle.properties
```

```properties
# Gradle Daemon JVM 参数（分配 4GB 堆内存）
org.gradle.jvmargs=-Xmx4096m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8

# Kotlin 代码风格
kotlin.code.style=official
```

### gradle/wrapper/gradle-wrapper.properties（Gradle 版本锁定）

```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
# 使用腾讯镜像加速下载（原始地址：services.gradle.org）
distributionUrl=https\://mirrors.cloud.tencent.com/gradle/gradle-9.3.1-all.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

### app/build.gradle.kts（应用模块构建配置）

```
applicationId  ：com.apk.claw.android
versionCode    ：1
versionName    ：0.0.1
compileSdk     ：36（API 36.1）
minSdk         ：28（Android 9.0）
targetSdk      ：36
Java 兼容性     ：VERSION_17
APK 命名规则    ：ApkClaw_v{versionName}_{yyyyMMdd_HHmmss}.apk
BuildConfig 字段：VERSION_INFO = git分支名_commitSHA
```

---

## 5. 编译命令

每次编译前需要在 PowerShell 中设置 JAVA_HOME（或配置系统环境变量永久生效）：

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
```

### 5.1 构建 Debug APK（开发用，不混淆）

```powershell
cd E:\work\ApkClaw
.\gradlew.bat assembleDebug
```

- 不开启代码混淆（`isMinifyEnabled = false`）
- 不开启资源压缩（`isShrinkResources = false`）
- 包含调试信息
- 使用 debug keystore 自动签名
- 输出路径：`app\build\outputs\apk\debug\ApkClaw_v{版本}_{时间戳}.apk`

### 5.2 构建 Release APK（发布用，混淆+压缩）

```powershell
cd E:\work\ApkClaw
.\gradlew.bat assembleRelease
```

- 开启代码混淆（`isMinifyEnabled = true`）
- 开启资源压缩（`isShrinkResources = true`）
- 使用 ProGuard 规则：`proguard-android-optimize.txt` + `proguard-rules.pro`
- **注意**：Release 包需要配置签名，否则无法安装到设备

### 5.3 清理构建缓存

```powershell
.\gradlew.bat clean
```

### 5.4 同时构建 Debug 和 Release

```powershell
.\gradlew.bat assemble
```

### 5.5 查看所有可用任务

```powershell
.\gradlew.bat tasks
```

### 5.6 构建并输出详细日志

```powershell
.\gradlew.bat assembleDebug --info
# 或查看完整堆栈
.\gradlew.bat assembleDebug --stacktrace
```

### 5.7 跳过测试加速构建

```powershell
.\gradlew.bat assembleDebug -x test
```

### 5.8 一次性命令（设置环境变量 + 编译，适合脚本调用）

```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:ANDROID_HOME = "C:\android-sdk"
.\gradlew.bat assembleDebug 2>&1
```

---

## 6. APK 输出位置

| 构建类型 | 输出目录 |
|---------|---------|
| Debug   | `app\build\outputs\apk\debug\` |
| Release | `app\build\outputs\apk\release\` |

**APK 命名格式：** `ApkClaw_v{versionName}_{yyyyMMdd_HHmmss}.apk`

示例：`ApkClaw_v0.0.1_20260324_162358.apk`（大小约 50MB）

### 安装到设备（需要 ADB）

```powershell
# USB 连接设备后安装
adb install "app\build\outputs\apk\debug\ApkClaw_v0.0.1_20260324_162358.apk"

# 覆盖安装（保留数据）
adb install -r "app\build\outputs\apk\debug\ApkClaw_v0.0.1_20260324_162358.apk"

# ADB 路径
C:\android-sdk\platform-tools\adb.exe
```

---

## 7. 依赖库版本

依赖统一在 `gradle/libs.versions.toml` 中管理：

### 构建工具

| 库 | 版本 |
|----|------|
| Android Gradle Plugin (AGP) | 9.1.0 |
| Gradle | 9.3.1 |

### Android / UI

| 库 | 版本 |
|----|------|
| androidx.core:core-ktx | 1.10.1 |
| androidx.appcompat:appcompat | 1.6.1 |
| com.google.android.material:material | 1.10.0 |
| androidx.constraintlayout:constraintlayout | 2.1.4 |
| androidx.lifecycle:lifecycle-runtime-ktx | 2.6.2 |
| androidx.lifecycle:lifecycle-viewmodel-ktx | 2.6.2 |
| io.github.petterpx:floatingx（悬浮窗） | 2.3.7 |
| com.drakeet.multitype:multitype（RecyclerView 多类型） | 4.3.0 |
| com.github.bumptech.glide:glide（图片加载） | 5.0.5 |
| jp.wasabeef:glide-transformations | 4.3.0 |

### AI / LLM

| 库 | 版本 |
|----|------|
| dev.langchain4j:langchain4j-core | 1.12.2 |
| dev.langchain4j:langchain4j-open-ai | 1.12.2 |
| dev.langchain4j:langchain4j-anthropic | 1.12.2 |

> 注意：OpenAI 和 Anthropic 模块排除了 `langchain4j-http-client-jdk`，改用 OkHttp 适配器以兼容 Android。

### 网络

| 库 | 版本 |
|----|------|
| com.squareup.okhttp3:okhttp | 4.12.0 |
| com.squareup.okhttp3:logging-interceptor | 4.12.0 |
| com.squareup.retrofit2:retrofit | 2.11.0 |
| com.squareup.retrofit2:converter-gson | 2.11.0 |
| com.github.mrmike:ok2curl（OkHttp 请求转 curl 日志） | 0.8.0 |

### 消息渠道 SDK

| 库 | 版本 |
|----|------|
| com.larksuite.oapi:oapi-sdk（飞书） | 2.5.3 |
| com.dingtalk.open:app-stream-client（钉钉） | 1.3.12 |

### 存储 / 工具

| 库 | 版本 |
|----|------|
| com.google.code.gson:gson | 2.13.2 |
| com.tencent:mmkv-static（高性能键值存储） | 2.3.0 |
| com.blankj:utilcodex（工具函数库） | 1.31.1 |
| com.google.zxing:core（二维码扫描） | 3.5.3 |
| org.nanohttpd:nanohttpd（内嵌 HTTP 服务器） | 2.3.1 |

### 测试

| 库 | 版本 |
|----|------|
| junit:junit | 4.13.2 |
| androidx.test.ext:junit | 1.1.5 |
| androidx.test.espresso:espresso-core | 3.5.1 |

---

## 8. 常见问题

### Q1: `JAVA_HOME is not set`

**原因**：系统未安装 JDK 或环境变量未配置。

**解决**：
```powershell
# 临时设置（当前 PowerShell 会话有效）
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# 永久设置（系统环境变量，需重启终端）
[System.Environment]::SetEnvironmentVariable("JAVA_HOME", "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot", "Machine")
```

---

### Q2: `SDK location not found`

**原因**：`local.properties` 文件不存在或 `sdk.dir` 路径错误。

**解决**：在项目根目录创建 `local.properties`，写入：
```properties
sdk.dir=C\:\\android-sdk
```
> 注意 Windows 路径中反斜杠要写成 `\\`，冒号前加转义 `\:`。

---

### Q3: `License for package Android SDK not accepted`

**原因**：SDK 许可证未接受。

**解决**：
```powershell
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$yes = "y`ny`ny`ny`ny`ny`ny`ny`ny`ny`n"
$yes | cmd /c "C:\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat --sdk_root=C:\android-sdk --licenses"
```

---

### Q4: Gradle 下载超时

**原因**：默认 Gradle 分发地址访问慢。

**当前配置**：已使用腾讯云镜像：
```
https://mirrors.cloud.tencent.com/gradle/gradle-9.3.1-all.zip
```

如需更换其他镜像，修改 `gradle/wrapper/gradle-wrapper.properties` 中的 `distributionUrl`。

---

### Q5: Android SDK 组件下载慢

**原因**：`sdkmanager` 从 Google 服务器下载，国内访问受限。

**解决**：
- 使用系统代理
- 使用 curl 手动下载再离线安装
- 确保 Gradle 构建时通过代理访问

---

### Q6: Release 包安装失败 / 签名问题

**原因**：Release 包需要配置正式签名。

**解决**：在 `app/build.gradle.kts` 的 `buildTypes.release` 中配置 `signingConfig`：
```kotlin
release {
    isMinifyEnabled = true
    isShrinkResources = true
    signingConfig = signingConfigs.getByName("release")
    // ...
}
```
并在 `local.properties` 中配置 keystore 路径和密码（不要提交到 Git）。

---

### Q7: 构建内存不足（OOM）

**原因**：Gradle Daemon 内存不足。

**当前配置**：已设置 4GB（`gradle.properties`）：
```properties
org.gradle.jvmargs=-Xmx4096m -XX:MaxMetaspaceSize=512m
```

如仍不足，可调大至 `-Xmx6144m`。

---

*文档自动生成于 2026-03-24，适用于 ApkClaw v0.0.1*
