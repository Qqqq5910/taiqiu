package com.apk.claw.android.v2.feature.template

import org.junit.Assert.assertEquals
import org.junit.Test

class V2TemplateViewModelTest {

    @Test
    fun primaryAction_incrementsClickCount_and_keepsSource() {
        val viewModel = V2TemplateViewModel(
            initialDestination = V2TemplateDestination(source = "unit-test"),
        )

        assertEquals("unit-test", viewModel.uiState.value.source)
        assertEquals(0, viewModel.uiState.value.clickCount)

        viewModel.onAction(V2TemplateAction.PrimaryButtonClicked)

        assertEquals("unit-test", viewModel.uiState.value.source)
        assertEquals(1, viewModel.uiState.value.clickCount)
    }

    @Test
    fun inputChanged_updatesNote() {
        val viewModel = V2TemplateViewModel()

        viewModel.onAction(V2TemplateAction.InputChanged("hello v2"))

        assertEquals("hello v2", viewModel.uiState.value.note)
    }
}
