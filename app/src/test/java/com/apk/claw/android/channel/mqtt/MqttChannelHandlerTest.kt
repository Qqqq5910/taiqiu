package com.apk.claw.android.channel.mqtt

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MqttChannelHandlerTest {

    @Test
    fun buildA2aExtraMetadata_includesStructuredDataJsonForAgentContext() {
        val metadata = MqttChannelHandler.buildA2aExtraMetadata(
            a2aId = "user_1",
            sessionId = "session_1",
            planId = "plan_1",
            extraData = mapOf(
                "dispatch_deadline" to "2026-07-02T19:50",
                "keep_alive_days" to 10,
            ),
            gson = Gson(),
        )

        assertEquals("user_1", metadata["a2a_id"])
        assertEquals("session_1", metadata["session_id"])
        assertEquals("plan_1", metadata["plan_id"])
        assertTrue(metadata["a2a_data_json"].orEmpty().contains("dispatch_deadline"))
        assertTrue(metadata["a2a_data_json"].orEmpty().contains("2026-07-02T19:50"))
    }

    @Test
    fun shouldInitConnection_returnsFalse_whenLoginSessionExistsButMqttCredentialsMissing() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = false,
            session = MqttChannelHandler.LoginSessionSnapshot(
                expiresAtMillis = 10_000L,
                mqttUsername = "",
                mqttPassword = "",
            ),
            currentMqttUsername = "",
            currentMqttPassword = "",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertFalse(shouldInit)
    }

    @Test
    fun shouldInitConnection_returnsTrue_whenManualMqttConfigExists() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = true,
            session = MqttChannelHandler.LoginSessionSnapshot(
                expiresAtMillis = 10_000L,
                mqttUsername = "",
                mqttPassword = "",
            ),
            currentMqttUsername = "",
            currentMqttPassword = "",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertTrue(shouldInit)
    }

    @Test
    fun shouldInitConnection_returnsTrue_whenLoginMqttCredentialsReady() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = false,
            session = MqttChannelHandler.LoginSessionSnapshot(
                expiresAtMillis = 10_000L,
                mqttUsername = "user_13800138000",
                mqttPassword = "access_1",
            ),
            currentMqttUsername = "user_13800138000",
            currentMqttPassword = "access_1",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertTrue(shouldInit)
    }

    @Test
    fun shouldInitConnection_returnsTrue_whenLoginSessionNeedsRefreshButCurrentMqttCredentialsExist() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = false,
            session = MqttChannelHandler.LoginSessionSnapshot(
                expiresAtMillis = 500L,
                mqttUsername = "user_13800138000",
                mqttPassword = "access_1",
            ),
            currentMqttUsername = "user_13800138000",
            currentMqttPassword = "access_1",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertTrue(shouldInit)
    }

    @Test
    fun shouldInitConnection_returnsTrue_whenNoLoginSessionButDefaultCredentialsExist() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = false,
            session = null,
            currentMqttUsername = "SwarmClaw_ZG266",
            currentMqttPassword = "SwarmClaw_ZG266",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertTrue(shouldInit)
    }

    @Test
    fun shouldInitConnection_returnsFalse_whenNoLoginSessionAndCredentialsCleared() {
        val shouldInit = MqttChannelHandler.shouldInitConnection(
            brokerUrl = "tcp://broker.example:1883",
            manualConfigured = false,
            session = null,
            currentMqttUsername = "",
            currentMqttPassword = "",
            nowMillis = 0L,
            refreshAheadMillis = 1_000L,
        )

        assertFalse(shouldInit)
    }

    @Test
    fun shouldStartConnect_returnsFalse_whenAlreadyConnected() {
        assertFalse(
            MqttChannelHandler.shouldStartConnect(
                connecting = false,
                isCurrentlyConnected = true,
            )
        )
    }

    @Test
    fun shouldStartConnect_returnsFalse_whenConnectAlreadyInProgress() {
        assertFalse(
            MqttChannelHandler.shouldStartConnect(
                connecting = true,
                isCurrentlyConnected = false,
            )
        )
    }

    @Test
    fun shouldStartConnect_returnsTrue_whenDisconnectedAndNotConnecting() {
        assertTrue(
            MqttChannelHandler.shouldStartConnect(
                connecting = false,
                isCurrentlyConnected = false,
            )
        )
    }
}
