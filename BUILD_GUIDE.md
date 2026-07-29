# SwarmClaw 编译与安装指南

本文档整理了项目开发过程中遇到的编译环境问题及其解决方案，旨在确保编译过程的稳定性。

## 1. 核心环境配置 (Critical)

### JAVA_HOME 配置
必须使用 **JDK 17**。如果系统中安装了多个 JDK，或者使用了 IDE 自带的 JRE，可能会导致 `jlink` 路径错误（常见报错：`jlink executable ... does not exist`）。

**解决方案：**
在执行编译命令前，务必明确设置 `JAVA_HOME`。

### Gradle 守护进程
如果修改了 SDK 路径或 JDK 环境，旧的 Gradle Daemon 可能会缓存错误的路径。
**解决方案：** 遇到顽固编译错误时，先执行 `./gradlew --stop`。

---

## 2. 常见问题排查

### 问题 A: `jlink executable ... does not exist`
*   **原因**: Gradle 尝试使用错误的 Java 环境进行 JdkImageTransform。
*   **修复**: 
    1.  停止所有 Gradle 进程：`./gradlew --stop`
    2.  确保 `gradle.properties` 中的 `org.gradle.java.home` 指向正确的 JDK 17 路径。
    3.  使用统一的编译脚本（见下文）。

### 问题 B: `jdk.internal...` 导入错误
*   **原因**: IDE 自动导入了 JDK 内部类，导致编译失败。
*   **修复**: 检查 `build.gradle.kts` 和源码，移除任何以 `jdk.internal` 开头的 import。

### 问题 C: `compileSdk` 版本冲突
*   **原因**: 部分 SDK 版本（如 36.1）在某些环境下可能导致 transform 失败。
*   **修复**: 优先使用 `compileSdk 35` 或 `36` 稳定版。

---

## 3. 标准一键编译脚本

为了避免路径问题，推荐使用项目根目录下的 `reinstall.ps1` 进行安装。

```powershell
# 脚本位置: reinstall.ps1
$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot"
./gradlew --stop
./gradlew installDebug
```
