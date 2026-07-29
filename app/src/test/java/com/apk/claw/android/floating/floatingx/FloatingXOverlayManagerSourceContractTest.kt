package com.apk.claw.android.floating.floatingx

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FloatingXOverlayManagerSourceContractTest {

    @Test
    fun source_resetToIdleBubbleClearsPublishTaskPayloadStore() {
        val source = File("src/main/java/com/apk/claw/android/floating/floatingx/FloatingXOverlayManager.kt").readText()
        val resetToIdleBlock = Regex(
            "private fun resetToIdleBubble\\(\\) \\{(.*?)val idleState = PublishTaskOverlayPresenter.present",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()

        assertTrue(source.contains("import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore"))
        assertTrue(resetToIdleBlock.contains("PublishTaskUiPayloadStore.clearAll()"))
    }
}
