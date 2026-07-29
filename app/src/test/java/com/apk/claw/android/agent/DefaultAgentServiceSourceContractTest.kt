package com.apk.claw.android.agent

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DefaultAgentServiceSourceContractTest {

    @Test
    fun source_cancelInterruptsRunningExecutorAndReportsCancelledFromCatchPath() {
        val source = defaultAgentServiceSource()
        val executeTaskBody = executeTaskBody(source)
        val cancelBody = cancelBody(source)

        assertTrue(executeTaskBody.contains("if (cancelled.get())"))
        assertTrue(executeTaskBody.contains("callback.onComplete(0, cancelMsg, 0, emptyList(), \"CANCELLED\")"))
        assertTrue(cancelBody.contains("executor?.shutdownNow()"))
        assertTrue(cancelBody.contains("executor = Executors.newSingleThreadExecutor()"))
    }

    private fun defaultAgentServiceSource(): String {
        return File("src/main/java/com/apk/claw/android/agent/DefaultAgentService.kt").readText()
    }

    private fun executeTaskBody(source: String): String {
        return Regex(
            "override fun executeTask\\(userPrompt: String, metadata: Map<String, String>, callback: AgentCallback\\) \\{(.*?)\\n    \\}",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }

    private fun cancelBody(source: String): String {
        return Regex(
            "override fun cancel\\(\\) \\{(.*?)\\n    \\}",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()
    }
}
