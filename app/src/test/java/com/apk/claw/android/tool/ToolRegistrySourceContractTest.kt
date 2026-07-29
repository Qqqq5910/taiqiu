package com.apk.claw.android.tool

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ToolRegistrySourceContractTest {

    @Test
    fun source_keepsFloatingOverlayToolOutOfPublicRegistry() {
        val source = File("src/main/java/com/apk/claw/android/tool/ToolRegistry.kt").readText()

        val activeLines = source.lines().map { it.trim() }.filterNot { it.startsWith("//") }

        assertFalse(activeLines.contains("register(FloatingOverlayTool())"))
        assertTrue(activeLines.contains("register(GetCurrentPageTool())"))
        assertTrue(source.contains("FloatingOverlayInternalExecutor"))
    }
}
