package com.apk.claw.android.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsViewModelTest {

    @Test
    fun onMenuItemClick_emitsLogoutAction_andCanBeCleared() {
        val viewModel = SettingsViewModel(autoRefresh = false)

        viewModel.onMenuItemClick(SettingsViewModel.MenuAction.LOGOUT)

        assertEquals(SettingsViewModel.MenuAction.LOGOUT, viewModel.menuClickEvent.value)

        viewModel.clearMenuClickEvent()

        assertNull(viewModel.menuClickEvent.value)
    }

    @Test
    fun menuAction_doesNotContainTestBusinessOverlayEntry() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsViewModel.MenuAction.valueOf("TEST_BUSINESS_OVERLAY")
        }
    }

    @Test
    fun menuAction_doesNotContainGenericFloatingOverlayChoiceEntry() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsViewModel.MenuAction.valueOf("TEST_ASSISTANT_HAPPY_PATH")
        }
    }

    @Test
    fun menuAction_doesNotContainGenericFloatingOverlayPanelEntry() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsViewModel.MenuAction.valueOf("TEST_FLOATINGX_ASSISTANT")
        }
    }

    @Test
    fun menuAction_containsAssistantOverlayStatesTestEntry() {
        assertEquals(
            SettingsViewModel.MenuAction.TEST_ASSISTANT_OVERLAY_STATES,
            SettingsViewModel.MenuAction.valueOf("TEST_ASSISTANT_OVERLAY_STATES")
        )
    }

    @Test
    fun onMenuItemClick_emitsAssistantOverlayStatesTestAction() {
        val viewModel = SettingsViewModel(autoRefresh = false)

        viewModel.onMenuItemClick(SettingsViewModel.MenuAction.TEST_ASSISTANT_OVERLAY_STATES)

        assertEquals(SettingsViewModel.MenuAction.TEST_ASSISTANT_OVERLAY_STATES, viewModel.menuClickEvent.value)
    }

    @Test
    fun buildMqttTrailingText_showsPendingRefresh_whenBrokerExistsButCredentialsMissing() {
        val text = SettingsViewModel.buildMqttTrailingText(
            brokerUrl = "tcp://broker.example:1883",
            mqttUsername = "",
            mqttPassword = "",
            manualConfigured = false,
            pendingText = "pending",
            unboundText = "unbound",
        )

        assertEquals("tcp://broker.example:1883 · pending", text)
    }

    @Test
    fun buildMqttTrailingText_returnsBrokerUrl_whenCredentialsReady() {
        val text = SettingsViewModel.buildMqttTrailingText(
            brokerUrl = "tcp://broker.example:1883",
            mqttUsername = "user_13800138000",
            mqttPassword = "access_1",
            manualConfigured = false,
            pendingText = "pending",
            unboundText = "unbound",
        )

        assertEquals("tcp://broker.example:1883", text)
    }

    @Test
    fun buildMqttTrailingText_returnsBrokerUrl_whenManualConfigUsesOpenBroker() {
        val text = SettingsViewModel.buildMqttTrailingText(
            brokerUrl = "tcp://broker.example:1883",
            mqttUsername = "",
            mqttPassword = "",
            manualConfigured = true,
            pendingText = "pending",
            unboundText = "unbound",
        )

        assertEquals("tcp://broker.example:1883", text)
    }
}
