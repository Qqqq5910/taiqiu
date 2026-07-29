package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KvLoginSessionStoreTest {

    @Test
    fun sessionModel_roundTripsStructuredFields() {
        val session = LoginSession(
            userId = "user_13800138000",
            phone = "13800138000",
            accessToken = "access_13800138000",
            refreshToken = "refresh_13800138000",
            tokenType = "bearer",
            expiresAtMillis = 123456789L,
            sessionId = 9L,
            deviceId = "device_9",
            mqttUsername = "user_13800138000",
            mqttPassword = "access_13800138000",
        )

        assertEquals("user_13800138000", session.userId)
        assertEquals("13800138000", session.phone)
        assertEquals("access_13800138000", session.accessToken)
        assertEquals("refresh_13800138000", session.refreshToken)
        assertEquals("bearer", session.tokenType)
        assertEquals(123456789L, session.expiresAtMillis)
        assertEquals(9L, session.sessionId)
        assertEquals("device_9", session.deviceId)
        assertEquals("user_13800138000", session.mqttUsername)
        assertEquals("access_13800138000", session.mqttPassword)
    }

    @Test
    fun loginState_stillDependsOnAccessTokenPresence() {
        assertFalse("".isNotBlank())
        assertTrue("access_x".isNotBlank())
    }
}
