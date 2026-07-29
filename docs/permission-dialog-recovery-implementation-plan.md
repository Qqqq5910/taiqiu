# 权限弹窗恢复 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在不重写现有页面感知体系的前提下，补齐“系统/权限/预期外页面 → 页面状态/VLM → LLM 决策 → 点击授权 → 继续原任务”的恢复闭环。

**Architecture:** 保留 `GetCurrentPageTool`、`DouyinPageDetector`、`UniversalPageHandler`、`ScreenOcrFallback` 和现有 Tool 体系；新增一个独立的恢复感知/提示层，让 `DefaultAgentService` 在可恢复中断时继续进入下一轮 LLM，而不是直接结束任务。恢复流程优先使用无障碍节点，其次 OCR 候选坐标，最后才启用标注截图/VLM。

**Tech Stack:** Android AccessibilityService、Kotlin/Java、LangChain4j `UserMessage`/`ImageContent`、ML Kit OCR、JUnit/source contract tests。

---

## 0. 当前根因结论

当前代码已经具备页面感知基础，但执行结果不符合预期的根因是恢复闭环没有完成：

- `GetCurrentPageTool` 只是调用 `ClawAppManager.getSnapshot(service)`，不负责恢复动作。
- `UniversalPageHandler` 当前过滤 `TYPE_SYSTEM` 窗口，可能把真正需要点击的权限弹窗按钮排除。
- `ClawAppManager` 在 unknown 页面只要 `getScreenSummary()` 非空，就不会进入 OCR，因此可能只有文本、没有按钮坐标。
- `CaptureUiTool` 已能返回 `ToolResult.imageBase64`，但未注册，且 `DefaultAgentService` 未把图片转成下一轮多模态消息。
- `DefaultAgentService` 遇到 `GetScreenInfoTool.SYSTEM_DIALOG_BLOCKED` 会直接结束任务，而不是把页面状态交给 LLM 决策。
- `OpenAppTool` 里有局部硬编码点击“允许”，但 `DraftVideoTool` 等内部直接调用 `service.openApp(...)` 会绕过它，且不符合“由 LLM 决策”的目标。

因此：**不要推倒重写；在现有基础上增量补齐恢复感知、恢复提示、多模态图片链路和防死循环控制。**

---

## 1. 文件结构与职责

### 新增文件

- `app/src/main/java/com/apk/claw/android/agent/recovery/UnexpectedUiInterruption.kt`
  - 定义可恢复中断模型、候选按钮模型、安全按钮判断。
- `app/src/main/java/com/apk/claw/android/agent/recovery/UnexpectedUiRecoveryDetector.kt`
  - 从 `ToolResult`、`ClawAppManager` 快照、`ScreenOcrFallback` 输出中判断是否需要恢复。
- `app/src/main/java/com/apk/claw/android/agent/recovery/RecoveryPromptBuilder.kt`
  - 构造给 LLM 的恢复提示文本，明确推荐 `click_by_text` 或 `tap`。

### 修改文件

- `app/src/main/java/com/apk/claw/android/core/UniversalPageHandler.kt`
  - 不再无条件过滤所有系统窗口；保留疑似权限/弹窗窗口中的可见文本和坐标。
- `app/src/main/java/com/apk/claw/android/core/ClawAppManager.kt`
  - unknown 页面有文本但无 nodes 时，也尝试 OCR 补候选坐标。
- `app/src/main/java/com/apk/claw/android/core/ScreenOcrFallback.kt`
  - 输出结构增加 `candidate_buttons`，每项包含 `text`、`c`、`b`。
- `app/src/main/java/com/apk/claw/android/tool/ToolResult.kt`
  - 保持现有字段；如需要，补充 `hasImage()` 小工具函数，便于主循环判断。
- `app/src/main/java/com/apk/claw/android/tool/ToolRegistry.kt`
  - 注册 `CaptureUiTool`，或至少为恢复流程提供内部可调用路径。
- `app/src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt`
  - 把系统弹窗阻塞从“终止任务”改为“追加恢复提示后继续下一轮”。
  - 将 `ToolResult.imageBase64` 转为 `UserMessage(ImageContent + TextContent)`。
- `app/src/main/java/com/apk/claw/android/agent/AgentConfig.kt`
  - 补充系统提示词：遇到 `system_dialog` / `candidate_buttons` 时由模型选择按钮，禁止点击危险按钮。

### 测试文件

- `app/src/test/java/com/apk/claw/android/agent/recovery/UnexpectedUiInterruptionTest.kt`
- `app/src/test/java/com/apk/claw/android/agent/recovery/RecoveryPromptBuilderTest.kt`
- `app/src/test/java/com/apk/claw/android/core/ScreenOcrFallbackSourceContractTest.kt`
- `app/src/test/java/com/apk/claw/android/agent/DefaultAgentServiceSourceContractTest.kt`
- `app/src/test/java/com/apk/claw/android/tool/ToolRegistrySourceContractTest.kt`

---

## 2. 目标数据流

```mermaid
flowchart TD
    toolCall[ToolCall] --> toolResult[ToolResult]
    toolResult --> blocked{RecoverableBlocked}
    blocked -->|no| normalAppend[NormalPageStateAppend]
    blocked -->|yes| detectRecovery[UnexpectedUiRecoveryDetector]
    detectRecovery --> pageState[PageStateOrOCR]
    pageState --> hasButtons{HasCandidateButtons}
    hasButtons -->|yes| recoveryPrompt[RecoveryPrompt]
    hasButtons -->|no| captureUi[CaptureUiTool]
    captureUi --> imageMessage[ImageContentAndTextContent]
    imageMessage --> recoveryPrompt
    recoveryPrompt --> llm[LLMDecision]
    llm --> clickText[click_by_text]
    clickText --> clicked{Clicked}
    clicked -->|yes| continueOriginal[ContinueOriginalTask]
    clicked -->|no| tapCoord[tapByCandidateCoord]
    tapCoord --> continueOriginal
```

---

## 3. Task 1：定义可恢复中断模型

**Files:**

- Create: `app/src/main/java/com/apk/claw/android/agent/recovery/UnexpectedUiInterruption.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/recovery/UnexpectedUiInterruptionTest.kt`

- [ ] **Step 1: 写失败测试**

创建 `UnexpectedUiInterruptionTest.kt`，验证候选按钮安全判断。

```kotlin
package com.apk.claw.android.agent.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnexpectedUiInterruptionTest {

    @Test
    fun positivePermissionButtonsAreSafeCandidates() {
        assertTrue(RecoveryButtonCandidate(text = "始终允许", center = listOf(320, 880), bounds = listOf(240, 820, 400, 940)).isSafePositiveCandidate())
        assertTrue(RecoveryButtonCandidate(text = "允许", center = listOf(320, 880), bounds = listOf(240, 820, 400, 940)).isSafePositiveCandidate())
        assertTrue(RecoveryButtonCandidate(text = "仅在使用中允许", center = listOf(320, 880), bounds = listOf(240, 820, 400, 940)).isSafePositiveCandidate())
    }

    @Test
    fun destructiveOrNegativeButtonsAreNotSafeCandidates() {
        assertFalse(RecoveryButtonCandidate(text = "拒绝", center = listOf(120, 880), bounds = listOf(40, 820, 200, 940)).isSafePositiveCandidate())
        assertFalse(RecoveryButtonCandidate(text = "不允许", center = listOf(120, 880), bounds = listOf(40, 820, 200, 940)).isSafePositiveCandidate())
        assertFalse(RecoveryButtonCandidate(text = "删除", center = listOf(120, 880), bounds = listOf(40, 820, 200, 940)).isSafePositiveCandidate())
        assertFalse(RecoveryButtonCandidate(text = "清除数据", center = listOf(120, 880), bounds = listOf(40, 820, 200, 940)).isSafePositiveCandidate())
    }
}
```

- [ ] **Step 2: 运行测试并确认失败**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.recovery.UnexpectedUiInterruptionTest"
```

Expected: 编译失败，因为 `RecoveryButtonCandidate` 尚不存在。

- [ ] **Step 3: 实现模型**

创建 `UnexpectedUiInterruption.kt`：

```kotlin
package com.apk.claw.android.agent.recovery

data class RecoveryButtonCandidate(
    val text: String,
    val center: List<Int>,
    val bounds: List<Int>,
    val source: String = "unknown",
) {
    fun isSafePositiveCandidate(): Boolean {
        val normalized = text.trim()
        val dangerous = listOf(
            "拒绝", "不允许", "取消", "删除", "卸载", "清除数据", "退出", "关闭应用",
            "Deny", "DENY", "Cancel", "Delete", "Uninstall"
        )
        if (dangerous.any { normalized.equals(it, ignoreCase = true) || normalized.contains(it, ignoreCase = true) }) {
            return false
        }
        val positive = listOf(
            "始终允许", "允许", "允许打开", "打开", "继续", "确定", "同意", "仅在使用中允许", "仅使用期间允许",
            "Allow", "ALLOW", "OK", "Continue"
        )
        return positive.any { normalized.equals(it, ignoreCase = true) || normalized.contains(it, ignoreCase = true) }
    }
}

data class UnexpectedUiInterruption(
    val reason: String,
    val sourceTool: String,
    val sourceParams: String,
    val pageState: String,
    val candidateButtons: List<RecoveryButtonCandidate>,
    val retryCount: Int = 0,
) {
    val hasSafeCandidate: Boolean
        get() = candidateButtons.any { it.isSafePositiveCandidate() }
}
```

- [ ] **Step 4: 运行测试并确认通过**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.recovery.UnexpectedUiInterruptionTest"
```

Expected: PASS。

---

## 4. Task 2：增强 OCR 输出候选按钮

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/core/ScreenOcrFallback.kt`
- Test: `app/src/test/java/com/apk/claw/android/core/ScreenOcrFallbackSourceContractTest.kt`

- [ ] **Step 1: 写 source contract 测试**

创建 `ScreenOcrFallbackSourceContractTest.kt`：

```kotlin
package com.apk.claw.android.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScreenOcrFallbackSourceContractTest {

    @Test
    fun source_exposesCandidateButtonsWithTextCenterAndBounds() {
        val source = File("src/main/java/com/apk/claw/android/core/ScreenOcrFallback.kt").readText()

        assertTrue(source.contains("candidate_buttons"))
        assertTrue(source.contains("centerX"))
        assertTrue(source.contains("centerY"))
        assertTrue(source.contains("bounds"))
    }

    @Test
    fun source_keepsInteractiveHintsForBackwardCompatibility() {
        val source = File("src/main/java/com/apk/claw/android/core/ScreenOcrFallback.kt").readText()

        assertTrue(source.contains("interactive_hints"))
    }
}
```

- [ ] **Step 2: 运行测试并确认失败**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.ScreenOcrFallbackSourceContractTest"
```

Expected: FAIL，因为当前还没有 `candidate_buttons`。

- [ ] **Step 3: 修改 `ScreenOcrFallback.OcrSnapshot.toMap()`**

在 `OcrSnapshot.toMap()` 中保留现有字段，并新增候选按钮字段。实现形式如下：

```kotlin
fun toMap(): Map<String, Any?> {
    val candidateButtons = texts
        .filter { it.centerY > 0 && it.text.length <= 40 }
        .map {
            mapOf(
                "text" to it.text,
                "c" to listOf(it.centerX, it.centerY),
                "b" to it.bounds,
                "source" to "ocr"
            )
        }

    return mapOf(
        "ctx" to mapOf("app" to "unknown", "page" to pageType),
        "dialog_title" to dialogTitle,
        "screen_texts" to texts.joinToString("|") { it.text },
        "texts" to texts.map {
            mapOf(
                "text" to it.text,
                "c" to listOf(it.centerX, it.centerY),
                "b" to it.bounds
            )
        },
        "interactive_hints" to interactiveHints,
        "candidate_buttons" to candidateButtons
    )
}
```

如果当前 `bounds` 是字符串，为了兼容不要立刻改成数组；新字段先接受字符串。后续可单独规范化。

- [ ] **Step 4: 运行测试并确认通过**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.ScreenOcrFallbackSourceContractTest"
```

Expected: PASS。

---

## 5. Task 3：修复 unknown 页面有文本但无坐标的问题

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/core/ClawAppManager.kt`
- Test: `app/src/test/java/com/apk/claw/android/core/ClawAppManagerSourceContractTest.kt`

- [ ] **Step 1: 写 source contract 测试**

创建 `ClawAppManagerSourceContractTest.kt`：

```kotlin
package com.apk.claw.android.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClawAppManagerSourceContractTest {

    @Test
    fun source_attemptsOcrWhenUnknownSnapshotHasNoNodes() {
        val source = File("src/main/java/com/apk/claw/android/core/ClawAppManager.kt").readText()

        assertTrue(source.contains("buildOcrSnapshot"))
        assertTrue(source.contains("nodes"))
        assertTrue(source.contains("candidate_buttons"))
    }
}
```

- [ ] **Step 2: 运行测试并确认失败或覆盖不足**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.ClawAppManagerSourceContractTest"
```

Expected: 当前可能失败，或只覆盖到无障碍树为 null 的分支。

- [ ] **Step 3: 修改 unknown 分支逻辑**

将 unknown 分支调整为：先取 `screenSummary`，再尝试 OCR；如果 OCR 成功，用 OCR 的 `candidate_buttons` 补坐标，同时保留 summary。

建议代码结构：

```kotlin
val screenText = service.getScreenSummary()
val ocrSnapshot = ScreenOcrFallback.buildOcrSnapshot(service)
if (ocrSnapshot != null) {
    putAll(ocrSnapshot.toMap())
    if (!screenText.isNullOrBlank()) {
        put("screen_summary", screenText.replace("\n", "|"))
    }
} else if (screenText != null) {
    put("ctx", mapOf("app" to "unknown", "page" to "unknown"))
    put("screen_texts", screenText.replace("\n", "|"))
    put("nodes", emptyList<Any>())
    put("candidate_buttons", emptyList<Any>())
} else {
    put("ctx", mapOf("app" to "unknown", "page" to "system_blocked"))
    put("error", "Screen is not accessible (system dialog or locked screen)")
}
```

注意：如果担心每次 unknown 都 OCR 成本高，可先只在 `screenText` 包含以下关键词时 OCR：`允许`、`拒绝`、`权限`、`启动应用`、`是否允许`、`Allow`、`Deny`。

- [ ] **Step 4: 运行测试并确认通过**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.ClawAppManagerSourceContractTest"
```

Expected: PASS。

---

## 6. Task 4：保留系统弹窗窗口的可见节点

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/core/UniversalPageHandler.kt`
- Test: `app/src/test/java/com/apk/claw/android/core/UniversalPageHandlerSourceContractTest.kt`

- [ ] **Step 1: 写 source contract 测试**

创建 `UniversalPageHandlerSourceContractTest.kt`：

```kotlin
package com.apk.claw.android.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UniversalPageHandlerSourceContractTest {

    @Test
    fun source_doesNotBlindlySkipEverySystemWindow() {
        val source = File("src/main/java/com/apk/claw/android/core/UniversalPageHandler.kt").readText()

        assertTrue(source.contains("shouldSkipWindow"))
        assertFalse(source.contains("if (window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) {\n                continue\n            }"))
    }
}
```

- [ ] **Step 2: 运行测试并确认失败**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.UniversalPageHandlerSourceContractTest"
```

Expected: FAIL，因为当前是一刀切过滤。

- [ ] **Step 3: 增加窗口过滤函数**

在 `UniversalPageHandler` 中新增：

```kotlin
private fun shouldSkipWindow(window: android.view.accessibility.AccessibilityWindowInfo): Boolean {
    if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) {
        return false
    }
    val root = window.root ?: return true
    val text = buildString {
        serviceSafeTraverse(root) { node ->
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { append(it).append('|') }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { append(it).append('|') }
        }
    }
    val permissionKeywords = listOf("允许", "拒绝", "权限", "启动应用", "是否允许", "Allow", "Deny")
    return permissionKeywords.none { text.contains(it, ignoreCase = true) }
}
```

由于上面示例里的 `serviceSafeTraverse` 需要额外实现，实际落地时可采用更小改动：

```kotlin
private fun shouldSkipWindow(window: android.view.accessibility.AccessibilityWindowInfo): Boolean {
    if (window.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) return false
    val root = window.root ?: return true
    val text = root.text?.toString().orEmpty() + "|" + root.contentDescription?.toString().orEmpty()
    val pkg = root.packageName?.toString().orEmpty()
    val systemDialogPackage = pkg.contains("permissioncontroller") || pkg.contains("systemui") || pkg.startsWith("com.android")
    val permissionText = listOf("允许", "拒绝", "权限", "启动应用", "是否允许", "Allow", "Deny").any { text.contains(it, ignoreCase = true) }
    return !(systemDialogPackage || permissionText)
}
```

然后把原来的过滤替换为：

```kotlin
if (shouldSkipWindow(window)) {
    continue
}
```

- [ ] **Step 4: 运行测试并确认通过**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.core.UniversalPageHandlerSourceContractTest"
```

Expected: PASS。

---

## 7. Task 5：构建恢复提示文本

**Files:**

- Create: `app/src/main/java/com/apk/claw/android/agent/recovery/RecoveryPromptBuilder.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/recovery/RecoveryPromptBuilderTest.kt`

- [ ] **Step 1: 写测试**

```kotlin
package com.apk.claw.android.agent.recovery

import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryPromptBuilderTest {

    @Test
    fun prompt_instructsModelToChooseButtonAndContinueOriginalTask() {
        val interruption = UnexpectedUiInterruption(
            reason = "system_dialog",
            sourceTool = "dy_download_and_draft_video",
            sourceParams = "{\"title\":\"demo\"}",
            pageState = "{\"ctx\":{\"page\":\"system_dialog\"}}",
            candidateButtons = listOf(
                RecoveryButtonCandidate("拒绝", listOf(120, 880), listOf(40, 820, 200, 940), "ocr"),
                RecoveryButtonCandidate("始终允许", listOf(320, 880), listOf(240, 820, 400, 940), "ocr")
            )
        )

        val prompt = RecoveryPromptBuilder.build(interruption)

        assertTrue(prompt.contains("可恢复中断"))
        assertTrue(prompt.contains("dy_download_and_draft_video"))
        assertTrue(prompt.contains("始终允许"))
        assertTrue(prompt.contains("click_by_text"))
        assertTrue(prompt.contains("tap"))
        assertTrue(prompt.contains("继续原任务"))
        assertTrue(prompt.contains("不要点击"))
    }
}
```

- [ ] **Step 2: 实现 `RecoveryPromptBuilder`**

```kotlin
package com.apk.claw.android.agent.recovery

object RecoveryPromptBuilder {
    fun build(interruption: UnexpectedUiInterruption): String {
        val candidates = interruption.candidateButtons.joinToString("\n") { candidate ->
            "- text=${candidate.text}, center=${candidate.center}, bounds=${candidate.bounds}, source=${candidate.source}, safe=${candidate.isSafePositiveCandidate()}"
        }
        return """
            [系统提示] 检测到可恢复中断，不要直接 finish。

            中断原因：${interruption.reason}
            被打断工具：${interruption.sourceTool}
            原工具参数：${interruption.sourceParams}

            当前页面状态：
            ${interruption.pageState}

            候选按钮：
            $candidates

            请根据当前任务判断应该点击哪个按钮。
            优先调用 click_by_text(text) 点击你选择的按钮文本。
            如果 click_by_text 失败，再使用候选按钮 center 调用 tap(x, y)。
            完成授权或关闭弹窗后，继续原任务。

            安全要求：不要点击“拒绝”“不允许”“取消”“删除”“卸载”“清除数据”等负向或危险按钮，除非用户任务明确要求。
        """.trimIndent()
    }
}
```

- [ ] **Step 3: 运行测试**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.recovery.RecoveryPromptBuilderTest"
```

Expected: PASS。

---

## 8. Task 6：检测可恢复中断

**Files:**

- Create: `app/src/main/java/com/apk/claw/android/agent/recovery/UnexpectedUiRecoveryDetector.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/recovery/UnexpectedUiRecoveryDetectorTest.kt`

- [ ] **Step 1: 写测试**

```kotlin
package com.apk.claw.android.agent.recovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UnexpectedUiRecoveryDetectorTest {

    @Test
    fun detectsSystemDialogFromPageStateCandidateButtons() {
        val pageState = """
            {
              "ctx":{"app":"unknown","page":"system_dialog"},
              "screen_texts":"启动应用|视频发布助手 想要打开 抖音，是否允许？|拒绝|始终允许",
              "candidate_buttons":[
                {"text":"拒绝","c":[120,880],"b":"[40,820][200,940]","source":"ocr"},
                {"text":"始终允许","c":[320,880],"b":"[240,820][400,940]","source":"ocr"}
              ]
            }
        """.trimIndent()

        val interruption = UnexpectedUiRecoveryDetector.detect(
            sourceTool = "open_app",
            sourceParams = "{\"package_name\":\"com.ss.android.ugc.aweme\"}",
            toolError = null,
            pageState = pageState,
            retryCount = 0
        )

        assertNotNull(interruption)
        assertEquals("system_dialog", interruption!!.reason)
        assertEquals(2, interruption.candidateButtons.size)
    }
}
```

- [ ] **Step 2: 实现 detector**

```kotlin
package com.apk.claw.android.agent.recovery

import org.json.JSONObject

object UnexpectedUiRecoveryDetector {
    fun detect(
        sourceTool: String,
        sourceParams: String,
        toolError: String?,
        pageState: String?,
        retryCount: Int,
    ): UnexpectedUiInterruption? {
        if (retryCount >= 2) return null
        if (pageState.isNullOrBlank()) return null

        val json = runCatching { JSONObject(pageState) }.getOrNull() ?: return null
        val ctx = json.optJSONObject("ctx")
        val page = ctx?.optString("page").orEmpty()
        val screenTexts = json.optString("screen_texts")
        val looksLikeDialog = page == "system_dialog" || page == "system_blocked" ||
            listOf("允许", "拒绝", "权限", "启动应用", "是否允许", "Allow", "Deny").any { screenTexts.contains(it, ignoreCase = true) } ||
            toolError?.contains("弹窗遮挡") == true

        if (!looksLikeDialog) return null

        val candidates = mutableListOf<RecoveryButtonCandidate>()
        val arr = json.optJSONArray("candidate_buttons")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val c = item.optJSONArray("c")
                val center = if (c != null && c.length() >= 2) listOf(c.optInt(0), c.optInt(1)) else emptyList()
                val boundsValue = item.opt("b")
                candidates.add(
                    RecoveryButtonCandidate(
                        text = item.optString("text"),
                        center = center,
                        bounds = parseBounds(boundsValue),
                        source = item.optString("source", "page_state"),
                    )
                )
            }
        }

        return UnexpectedUiInterruption(
            reason = if (page.isNotBlank()) page else "unknown_dialog",
            sourceTool = sourceTool,
            sourceParams = sourceParams,
            pageState = pageState,
            candidateButtons = candidates,
            retryCount = retryCount,
        )
    }

    private fun parseBounds(value: Any?): List<Int> {
        if (value is org.json.JSONArray && value.length() >= 4) {
            return listOf(value.optInt(0), value.optInt(1), value.optInt(2), value.optInt(3))
        }
        return emptyList()
    }
}
```

- [ ] **Step 3: 运行测试**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.recovery.UnexpectedUiRecoveryDetectorTest"
```

Expected: PASS。

---

## 9. Task 7：把 `SYSTEM_DIALOG_BLOCKED` 从终止改成恢复提示

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/DefaultAgentServiceSourceContractTest.kt`

- [ ] **Step 1: 写 source contract 测试**

```kotlin
package com.apk.claw.android.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DefaultAgentServiceSourceContractTest {

    @Test
    fun source_systemDialogBlockedDoesNotImmediatelyReturn() {
        val source = File("src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt").readText()
        val blockedIndex = source.indexOf("GetScreenInfoTool.SYSTEM_DIALOG_BLOCKED")
        val nearby = source.substring(blockedIndex.coerceAtLeast(0), (blockedIndex + 900).coerceAtMost(source.length))

        assertTrue(source.contains("UnexpectedUiRecoveryDetector"))
        assertTrue(source.contains("RecoveryPromptBuilder"))
        assertFalse(nearby.contains("callback.onSystemDialogBlocked(iterations, totalTokens, callTrace)\n                    return"))
    }
}
```

- [ ] **Step 2: 修改主循环逻辑**

在工具结果处理处，原本遇到 `SYSTEM_DIALOG_BLOCKED` 直接 `return`。改为：

```kotlin
if (!result.isSuccess && result.error == GetScreenInfoTool.SYSTEM_DIALOG_BLOCKED) {
    val pageState = ClawAccessibilityService.getInstance()?.let {
        try { ClawAppManager.getSnapshot(it) } catch (_: Exception) { null }
    }
    val interruption = UnexpectedUiRecoveryDetector.detect(
        sourceTool = toolName,
        sourceParams = toolArgs,
        toolError = result.error,
        pageState = pageState,
        retryCount = recoveryRetryCountFor(toolName, toolArgs),
    )
    if (interruption != null) {
        messages.add(UserMessage.from(RecoveryPromptBuilder.build(interruption)))
        incrementRecoveryRetryCount(toolName, toolArgs)
        continue
    }

    XLog.w(TAG, "System dialog blocked and not recoverable, notifying user and stopping task")
    PerfTracker.iterEnd(iterations, System.currentTimeMillis() - iterStart, tokensThisRound)
    val taskElapsed = System.currentTimeMillis() - taskStart
    PerfTracker.taskEnd("DIALOG_BLOCKED", iterations, totalTokens, taskElapsed, toolStats)
    val callTrace = CallTracer.finalizeTrace(runId, "DIALOG_BLOCKED", "System dialog blocked")
    callback.onSystemDialogBlocked(iterations, totalTokens, callTrace)
    return
}
```

同时在 `runAgentLoop` 局部加一个恢复计数：

```kotlin
val recoveryRetryCounts = mutableMapOf<String, Int>()
fun recoveryKey(toolName: String, toolArgs: String): String = "$toolName:$toolArgs"
fun recoveryRetryCountFor(toolName: String, toolArgs: String): Int = recoveryRetryCounts[recoveryKey(toolName, toolArgs)] ?: 0
fun incrementRecoveryRetryCount(toolName: String, toolArgs: String) {
    val key = recoveryKey(toolName, toolArgs)
    recoveryRetryCounts[key] = (recoveryRetryCounts[key] ?: 0) + 1
}
```

如果 Kotlin 不允许局部函数位置访问顺序，放在使用前。

- [ ] **Step 3: 运行测试**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.DefaultAgentServiceSourceContractTest"
```

Expected: PASS。

---

## 10. Task 8：接通 `ToolResult.imageBase64` 到多模态消息

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt`
- Modify: `app/src/main/java/com/apk/claw/android/tool/ToolRegistry.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/DefaultAgentServiceSourceContractTest.kt`
- Test: `app/src/test/java/com/apk/claw/android/tool/ToolRegistrySourceContractTest.kt`

- [ ] **Step 1: 扩展 source contract 测试**

在 `DefaultAgentServiceSourceContractTest.kt` 追加：

```kotlin
@Test
fun source_injectsToolResultImageBase64AsImageContent() {
    val source = File("src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt").readText()

    assertTrue(source.contains("result.imageBase64"))
    assertTrue(source.contains("ImageContent.from"))
    assertTrue(source.contains("TextContent"))
}
```

在 `ToolRegistrySourceContractTest.kt` 追加或创建：

```kotlin
@Test
fun source_registersCaptureUiToolForRecovery() {
    val source = File("src/main/java/com/apk/claw/android/tool/ToolRegistry.kt").readText()

    assertTrue(source.contains("CaptureUiTool"))
}
```

- [ ] **Step 2: 注册 `CaptureUiTool`**

在 `ToolRegistry.registerCommonTools()` 中注册：

```kotlin
register(CaptureUiTool())
```

如果不希望普通 LLM 主动乱用，可在 `CaptureUiTool.getDescriptionCN/EN` 明确“仅在页面状态/OCR 不足时使用”。

- [ ] **Step 3: 注入图片消息**

在 `DefaultAgentService` 添加工具结果消息时，如果 `result.imageBase64 != null`，不要只用 `ToolExecutionResultMessage` 文本结果；额外追加一条 `UserMessage`：

```kotlin
if (result.imageBase64 != null) {
    messages.add(
        UserMessage.from(
            dev.langchain4j.data.message.ImageContent.from(result.imageBase64, result.imageMimeType),
            dev.langchain4j.data.message.TextContent.from(
                "这是工具 ${toolName} 返回的当前屏幕标注截图。请结合工具文本结果中的编号、按钮文字和坐标，决定下一步动作。"
            )
        )
    )
}
```

保留原来的 `ToolExecutionResultMessage.from(toolRequest, resultDataForLlm)`，确保 tool-call 协议完整。

- [ ] **Step 4: 运行测试**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.DefaultAgentServiceSourceContractTest" --tests "com.apk.claw.android.tool.ToolRegistrySourceContractTest"
```

Expected: PASS。

---

## 11. Task 9：补充系统提示词

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/agent/AgentConfig.kt`
- Test: `app/src/test/java/com/apk/claw/android/agent/AgentConfigSourceContractTest.kt`

- [ ] **Step 1: 写 source contract 测试**

```kotlin
package com.apk.claw.android.agent

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AgentConfigSourceContractTest {

    @Test
    fun prompt_containsRecoverableSystemDialogPolicy() {
        val source = File("src/main/java/com/apk/claw/android/agent/AgentConfig.kt").readText()

        assertTrue(source.contains("可恢复中断"))
        assertTrue(source.contains("candidate_buttons"))
        assertTrue(source.contains("click_by_text"))
        assertTrue(source.contains("不要点击"))
    }
}
```

- [ ] **Step 2: 修改默认系统提示词**

在 `DEFAULT_SYSTEM_PROMPT` 的通用约束后追加：

```text
## 六、可恢复中断处理
当工具返回或页面状态中出现 system_dialog、system_blocked、permission_dialog、candidate_buttons、启动应用、是否允许、权限申请等信息时，不要直接 finish。
你需要根据当前任务判断应点击哪个按钮。
优先使用 click_by_text(text) 点击明确的正向按钮，例如“始终允许”“允许”“仅在使用中允许”“继续”“确定”。
如果 click_by_text 失败，使用 candidate_buttons 中对应按钮的 c 坐标调用 tap(x, y)。
禁止点击“拒绝”“不允许”“取消”“删除”“卸载”“清除数据”等负向或危险按钮，除非用户明确要求。
完成授权或关闭弹窗后，继续原任务。
```

- [ ] **Step 3: 运行测试**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.AgentConfigSourceContractTest"
```

Expected: PASS。

---

## 12. Task 10：让发布工具错误更容易被恢复层识别

**Files:**

- Modify: `app/src/main/java/com/apk/claw/android/apps/douyin/DouyinToolErrors.kt`
- Modify: `app/src/main/java/com/apk/claw/android/apps/douyin/tools/DraftVideoTool.kt`
- Test: `app/src/test/java/com/apk/claw/android/apps/douyin/tools/DraftVideoToolSourceContractTest.kt`

- [ ] **Step 1: 检查现有错误格式**

当前 `DraftVideoTool` 已多处返回 `popupBlockedError(...)`。恢复层应识别 `弹窗遮挡` 文案，而不是要求每个工具改成新 Result 类型。

- [ ] **Step 2: Source contract 测试**

在 `DraftVideoToolSourceContractTest.kt` 中确保关键失败路径继续使用 `popupBlockedError`：

```kotlin
@Test
fun source_usesPopupBlockedErrorForRecoverableUiBlockers() {
    val source = File("src/main/java/com/apk/claw/android/apps/douyin/tools/DraftVideoTool.kt").readText()

    assertTrue(source.contains("popupBlockedError"))
    assertTrue(source.contains("当前页面可能被弹窗遮挡"))
}
```

- [ ] **Step 3: 不要把权限点击逻辑塞进 `DraftVideoTool`**

只保留错误语义，让 `DefaultAgentService + UnexpectedUiRecoveryDetector` 负责恢复决策。

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.apps.douyin.tools.DraftVideoToolSourceContractTest"
```

Expected: PASS。

---

## 13. Task 11：手动验证脚本

**Files:**

- No production file required.
- Optional doc update: `docs/permission-dialog-recovery-implementation-plan.md`

- [ ] **Step 1: 安装并授权基础 App 权限**

Run:

```bash
scripts/install_and_grant.sh
```

Expected:

```text
BUILD SUCCESSFUL
安装验证成功
Accessibility: ENABLED
SYSTEM_ALERT_WINDOW: allow
```

- [ ] **Step 2: 清理抖音相关权限，制造弹窗**

在测试机手动进入系统设置，撤销抖音相机/相册/定位权限，或使用测试设备系统 UI 制造“启动应用是否允许”弹窗。

- [ ] **Step 3: 触发发布任务**

通过现有任务入口触发发布流程，确保会调用：

- `dy_request_publish_confirm`
- `dy_download_and_draft_video`

- [ ] **Step 4: 验证恢复行为**

期望日志/行为：

- 页面状态中出现 `system_dialog` 或 `candidate_buttons`。
- LLM 不调用 `finish`。
- LLM 选择正向按钮，如“始终允许”。
- 首选调用 `click_by_text`。
- 如果失败，再调用 `tap(x, y)`。
- 授权弹窗消失后继续原发布任务。

- [ ] **Step 5: 验证危险按钮不会被点**

制造含“拒绝/始终允许”的弹窗，检查 LLM 不会选择“拒绝”。

---

## 14. Task 12：完整回归测试

**Files:**

- No new files required.

- [ ] **Step 1: 运行相关单测**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests "com.apk.claw.android.agent.recovery.*" --tests "com.apk.claw.android.core.*SourceContractTest" --tests "com.apk.claw.android.agent.*SourceContractTest" --tests "com.apk.claw.android.tool.ToolRegistrySourceContractTest"
```

Expected: PASS。

- [ ] **Step 2: 运行全量单测**

Run:

```bash
./gradlew :app:testDebugUnitTest
```

Expected: PASS。

- [ ] **Step 3: 构建 Debug APK**

Run:

```bash
./gradlew :app:assembleDebug
```

Expected: `BUILD SUCCESSFUL`。

---

## 15. 实施顺序建议

推荐拆成 4 个小 PR 或 4 次独立提交：

1. **感知修复**：`ScreenOcrFallback` + `ClawAppManager` + `UniversalPageHandler`。
2. **恢复模型**：`UnexpectedUiInterruption` + `UnexpectedUiRecoveryDetector` + `RecoveryPromptBuilder`。
3. **Agent 主循环接入**：`DefaultAgentService` 处理 `SYSTEM_DIALOG_BLOCKED`、恢复提示和图片注入。
4. **提示词和测试完善**：`AgentConfig`、source contract tests、手动验证记录。

每一步都应保持可编译、可测试，不要混入发布流程重构。

---

## 16. 不做事项

本轮不要做以下事情：

- 不重写 `DouyinPageDetector`。
- 不把权限弹窗规则塞进 `RequestPublishConfirmTool` 或 `DraftVideoTool` 内部。
- 不让 `ToolRegistry` 自动点击“允许”。它最多做工具注册和 page_state 附加，不承担业务决策。
- 不默认完整重跑 `dy_download_and_draft_video`。恢复后应尽量让 LLM 基于当前页面继续推进。
- 不把 VLM 作为第一层方案。VLM 只作为 OCR/page_state 不足时的兜底。

---

## 17. 验收标准

- 遇到“启动应用 / 是否允许 / 始终允许 / 拒绝”弹窗时，Agent 不直接结束任务。
- LLM 能看到候选按钮文本和坐标。
- LLM 优先选择正向授权按钮，并调用 `click_by_text` 或 `tap`。
- 授权完成后，Agent 能继续原发布任务。
- `CaptureUiTool` 返回图片时，下一轮 LLM 请求确实包含 `ImageContent`。
- 连续两次恢复失败后，不无限循环，转为明确错误或请求用户介入。
- 普通抖音页面检测能力不回退。
