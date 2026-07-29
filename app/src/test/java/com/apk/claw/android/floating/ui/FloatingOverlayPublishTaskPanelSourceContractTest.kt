package com.apk.claw.android.floating.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FloatingOverlayPublishTaskPanelSourceContractTest {

    @Test
    fun source_descriptionRowUsesScrollableFourAndHalfLineValueOnly() {
        val source = File("src/main/java/com/apk/claw/android/floating/ui/FloatingOverlayPublishTaskPanel.kt").readText()
        val rowsBlock = Regex(
            "val rows = listOfNotNull\\((.*?)\\)\\s*rows\\.forEachIndexed",
            RegexOption.DOT_MATCHES_ALL,
        ).find(source)?.groupValues?.get(1).orEmpty()

        assertTrue(source.contains("import androidx.compose.foundation.layout.heightIn"))
        assertTrue(source.contains("private const val PUBLISH_TASK_DESCRIPTION_VISIBLE_LINES = 4.5f"))
        assertTrue(rowsBlock.contains("card.titleRow?.let { it to false }"))
        assertTrue(rowsBlock.contains("card.descriptionRow?.let { it to true }"))
        assertTrue(rowsBlock.contains("card.hashtagsRow?.let { it to false }"))
        assertTrue(rowsBlock.contains("card.poiRow?.let { it to false }"))
        assertTrue(source.contains("limitValueToFourAndHalfLines = limitValueToFourAndHalfLines"))
        assertTrue(source.contains("descriptionLineHeight.toPx() * PUBLISH_TASK_DESCRIPTION_VISIBLE_LINES"))
        assertTrue(source.contains(".heightIn(max = descriptionValueMaxHeight)"))
        assertTrue(source.contains(".verticalScroll(rememberScrollState())"))
    }
}
