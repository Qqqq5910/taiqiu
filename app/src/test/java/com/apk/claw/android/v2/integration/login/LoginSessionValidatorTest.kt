package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginSessionValidatorTest {

    @Test
    fun needsRefresh_returnsTrue_whenExpiryWithinThreshold() {
        val now = 1_000L
        val validator = LoginSessionValidator(
            nowProvider = { now },
            refreshAheadMillis = 24L * 60L * 60L * 1000L,
        )
        val session = sampleSession(expiresAtMillis = now + 1_000L)

        assertTrue(validator.needsRefresh(session))
    }

    @Test
    fun needsRefresh_returnsFalse_whenExpiryIsFarEnough() {
        val now = 1_000L
        val validator = LoginSessionValidator(
            nowProvider = { now },
            refreshAheadMillis = 24L * 60L * 60L * 1000L,
        )
        val session = sampleSession(expiresAtMillis = now + 3L * 24L * 60L * 60L * 1000L)

        assertFalse(validator.needsRefresh(session))
    }

    @Test
    fun isStructurallyValid_requiresAllAuthFields() {
        val validator = LoginSessionValidator()

        assertTrue(validator.isStructurallyValid(sampleSession()))
        assertFalse(validator.isStructurallyValid(sampleSession(accessToken = "")))
        assertFalse(validator.isStructurallyValid(sampleSession(refreshToken = "")))
        assertFalse(validator.isStructurallyValid(sampleSession(deviceId = "")))
        assertFalse(validator.isStructurallyValid(sampleSession(mqttUsername = "")))
        assertFalse(validator.isStructurallyValid(sampleSession(mqttPassword = "")))
    }

    private fun sampleSession(
        userId: String = "user_1",
        phone: String = "13800138000",
        accessToken: String = "access_1",
        refreshToken: String = "refresh_1",
        tokenType: String = "bearer",
        expiresAtMillis: Long = 10_000L,
        sessionId: Long = 1L,
        deviceId: String = "device_1",
        mqttUsername: String = "user_13800138000",
        mqttPassword: String = "access_1",
    ) = LoginSession(
        userId = userId,
        phone = phone,
        accessToken = accessToken,
        refreshToken = refreshToken,
        tokenType = tokenType,
        expiresAtMillis = expiresAtMillis,
        sessionId = sessionId,
        deviceId = deviceId,
        mqttUsername = mqttUsername,
        mqttPassword = mqttPassword,
    )
}
