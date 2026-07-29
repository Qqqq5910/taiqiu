package com.apk.claw.android.assistant.sync

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TaskOrchestratorExecutionPortSourceContractTest {

    @Test
    fun source_cancelTaskDispatchRunsCancelSideEffectBeforeCancellingTask() {
        val source = executionPortSource()
        val cancelBranch = cancelTaskBranch(source)

        assertTrue(source.contains("private val onCancelDispatched: () -> Unit = {}"))
        assertTrue(cancelBranch.contains("onCancelDispatched()"))
        assertTrue(cancelBranch.contains("taskOrchestrator.cancelCurrentTask()"))
        assertTrue(cancelBranch.indexOf("onCancelDispatched()") < cancelBranch.indexOf("taskOrchestrator.cancelCurrentTask()"))
    }

    private fun executionPortSource(): String {
        return File("src/main/java/com/apk/claw/android/assistant/sync/TaskOrchestratorExecutionPort.kt").readText()
    }

    private fun cancelTaskBranch(source: String): String {
        return Regex(
            "is AssistantExecutionCommand\\.CancelTask -> \\{(.*?)\\n\\s*}\\n\\s*is AssistantExecutionCommand\\.RetryTask",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }
}
