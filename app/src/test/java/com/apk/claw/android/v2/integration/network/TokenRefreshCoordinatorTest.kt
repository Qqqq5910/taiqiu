package com.apk.claw.android.v2.integration.network

import com.apk.claw.android.v2.integration.login.LoginIntegration
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TokenRefreshCoordinatorTest {

    @Test
    fun refreshIfNeeded_returnsResultsForConcurrentCalls() = runTest {
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2")
        val integration = FakeLoginIntegration(refreshed)
        val coordinator = TokenRefreshCoordinator(integration)
        val current = sampleSession()

        val results = listOf(
            async { coordinator.refreshIfNeeded(current) },
            async { coordinator.refreshIfNeeded(current) },
        ).awaitAll()

        assertEquals(2, integration.refreshCallCount)
        assertNotNull(results[0])
        assertNotNull(results[1])
    }

    private fun sampleSession(
        accessToken: String = "access_1",
        refreshToken: String = "refresh_1",
    ) = LoginSession(
        userId = "user_1",
        phone = "13800138000",
        accessToken = accessToken,
        refreshToken = refreshToken,
        tokenType = "bearer",
        expiresAtMillis = 10_000L,
        sessionId = 1L,
        deviceId = "device_1",
        mqttUsername = "user_13800138000",
        mqttPassword = accessToken,
    )

    private class FakeLoginIntegration(
        private val refreshedSession: LoginSession,
    ) : LoginIntegration {
        var refreshCallCount: Int = 0

        override suspend fun sendVerificationCode(phone: String): SendCodeResult = SendCodeResult(success = true)
        override suspend fun login(phone: String, code: String): LoginResult = LoginResult(success = true, session = refreshedSession)
        override fun readSession(): LoginSession? = refreshedSession
        override suspend fun refreshSession(session: LoginSession): LoginSession? {
            refreshCallCount += 1
            return refreshedSession
        }
        override suspend fun logout() = Unit
        override fun clearSession() = Unit
    }
}
