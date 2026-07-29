package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginSessionChangeDetectorTest {

    @Test
    fun shouldForceMqttReconnect_returnsFalse_whenSessionIsUnchanged() {
        val original = sampleSession()
        val refreshed = original.copy(expiresAtMillis = 20_000L)

        assertFalse(LoginSessionChangeDetector.shouldForceMqttReconnect(original, refreshed))
    }

    @Test
    fun shouldForceMqttReconnect_returnsTrue_whenAccessTokenChanges() {
        val original = sampleSession(accessToken = "access_old")
        val refreshed = original.copy(accessToken = "access_new")

        assertTrue(LoginSessionChangeDetector.shouldForceMqttReconnect(original, refreshed))
    }

    @Test
    fun shouldForceMqttReconnect_returnsTrue_whenRefreshTokenChanges() {
        val original = sampleSession(refreshToken = "refresh_old")
        val refreshed = original.copy(refreshToken = "refresh_new")

        assertTrue(LoginSessionChangeDetector.shouldForceMqttReconnect(original, refreshed))
    }

    @Test
    fun shouldForceMqttReconnect_returnsTrue_whenMqttUsernameChanges() {
        val original = sampleSession(mqttUsername = "mqtt_user_old")
        val refreshed = original.copy(mqttUsername = "mqtt_user_new")

        assertTrue(LoginSessionChangeDetector.shouldForceMqttReconnect(original, refreshed))
    }

    @Test
    fun shouldForceMqttReconnect_returnsTrue_whenMqttPasswordChanges() {
        val original = sampleSession(mqttPassword = "mqtt_password_old")
        val refreshed = original.copy(mqttPassword = "mqtt_password_new")

        assertTrue(LoginSessionChangeDetector.shouldForceMqttReconnect(original, refreshed))
    }

    private fun sampleSession(
        accessToken: String = "access_1",
        refreshToken: String = "refresh_1",
        mqttUsername: String = "mqtt_user_1",
        mqttPassword: String = "mqtt_password_1",
    ) = LoginSession(
        userId = "user_1",
        phone = "13800138000",
        accessToken = accessToken,
        refreshToken = refreshToken,
        tokenType = "bearer",
        expiresAtMillis = 10_000L,
        sessionId = 1L,
        deviceId = "device_1",
        mqttUsername = mqttUsername,
        mqttPassword = mqttPassword,
    )
}
