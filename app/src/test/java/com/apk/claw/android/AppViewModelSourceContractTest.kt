package com.apk.claw.android

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppViewModelSourceContractTest {

    @Test
    fun source_cancelCurrentTaskResetsFloatingOverlayToIdle() {
        val source = appViewModelSource()
        val cancelCurrentTaskBody = cancelCurrentTaskBody(source)
        val cancelOverlayHelperBody = cancelFloatingOverlayInteractionAndResetToIdleBody(source)
        val resetHelperBody = resetFloatingOverlayToIdleBody(source)

        assertTrue(cancelCurrentTaskBody.contains("cancelFloatingOverlayInteractionAndResetToIdle()"))
        assertTrue(cancelCurrentTaskBody.contains("taskOrchestrator.cancelCurrentTask()"))
        assertTrue(cancelOverlayHelperBody.contains("FloatingOverlayBridge.cancelAll()"))
        assertTrue(cancelOverlayHelperBody.contains("resetFloatingOverlayToIdle()"))
        assertTrue(resetHelperBody.contains("FloatingXOverlayManager.resetToIdle()"))
    }

    @Test
    fun source_remoteCancelExecutionPortUsesFloatingOverlayIdleReset() {
        val source = appViewModelSource()
        val executionPortBlock = executionPortBlock(source)

        assertTrue(executionPortBlock.contains("taskOrchestrator = taskOrchestrator"))
        assertTrue(executionPortBlock.contains("onCancelDispatched = ::cancelFloatingOverlayInteractionAndResetToIdle"))
    }

    private fun appViewModelSource(): String {
        return File("src/main/java/com/apk/claw/android/AppViewModel.kt").readText()
    }

    private fun cancelCurrentTaskBody(source: String): String {
        return Regex(
            "fun cancelCurrentTask\\(\\) \\{(.*?)\\n    \\}",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }

    private fun cancelFloatingOverlayInteractionAndResetToIdleBody(source: String): String {
        return Regex(
            "private fun cancelFloatingOverlayInteractionAndResetToIdle\\(\\) \\{(.*?)\\n    \\}",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }

    private fun resetFloatingOverlayToIdleBody(source: String): String {
        return Regex(
            "private fun resetFloatingOverlayToIdle\\(\\) \\{(.*?)\\n    \\}",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }

    private fun executionPortBlock(source: String): String {
        return Regex(
            "TaskOrchestratorExecutionPort\\((.*?)\\n    \\)",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }
}
