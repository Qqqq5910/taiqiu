package com.apk.claw.android.floating

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayInternalExecutorTest {

    @Test
    fun execute_returnsErrorForUnsupportedActionWithoutToolRegistry() {
        val result = FloatingOverlayInternalExecutor.execute(
            mapOf("action" to "unsupported_action"),
        )

        assertFalse(result.isSuccess)
        assertTrue(result.error.orEmpty().contains("Unsupported floating_overlay action"))
    }
}
