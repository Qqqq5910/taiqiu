package com.apk.claw.android.v2.integration.network

import com.apk.claw.android.v2.integration.login.LoginIntegration
import com.apk.claw.android.v2.integration.login.LoginSessionStore
import com.apk.claw.android.v2.integration.login.LoginSessionValidator
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthorizedRequestExecutorTest {

    @Test
    fun execute_refreshesBeforeRequest_whenSessionNearExpiry() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 50_000L)
        val store = FakeStore(original)
        val integration = FakeLoginIntegration(refreshed)
        val executor = AuthorizedRequestExecutor(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            tokenRefreshCoordinator = TokenRefreshCoordinator(integration),
        )

        val result = executor.execute { "ok" }

        assertEquals("ok", result)
        assertEquals(1, integration.refreshCallCount)
        assertEquals(refreshed, store.session)
    }

    @Test
    fun execute_retriesOnceAfterUnauthorized() = runTest {
        val original = sampleSession(expiresAtMillis = 50_000L)
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 60_000L)
        val store = FakeStore(original)
        val integration = FakeLoginIntegration(refreshed)
        val executor = AuthorizedRequestExecutor(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            tokenRefreshCoordinator = TokenRefreshCoordinator(integration),
        )
        var attempt = 0

        val result = executor.execute {
            attempt += 1
            if (attempt == 1) {
                throw V2NetworkException.Unauthorized("401")
            }
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(2, attempt)
        assertEquals(1, integration.refreshCallCount)
        assertEquals(refreshed, store.session)
    }

    @Test
    fun execute_clearsSession_whenRefreshFails() = runTest {
        val original = sampleSession(expiresAtMillis = 50_000L)
        val store = FakeStore(original)
        val integration = FakeLoginIntegration(refreshedSession = null)
        val executor = AuthorizedRequestExecutor(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            tokenRefreshCoordinator = TokenRefreshCoordinator(integration),
        )

        try {
            executor.execute {
                throw V2NetworkException.Unauthorized("401")
            }
        } catch (error: V2NetworkException.Unauthorized) {
            assertTrue(store.wasCleared)
            assertNull(store.session)
        }
    }

    private fun sampleSession(
        accessToken: String = "access_1",
        refreshToken: String = "refresh_1",
        expiresAtMillis: Long = 10_000L,
    ) = LoginSession(
        userId = "user_1",
        phone = "13800138000",
        accessToken = accessToken,
        refreshToken = refreshToken,
        tokenType = "bearer",
        expiresAtMillis = expiresAtMillis,
        sessionId = 1L,
        deviceId = "device_1",
        mqttUsername = "user_13800138000",
        mqttPassword = accessToken,
    )

    private class FakeStore(initial: LoginSession?) : LoginSessionStore {
        var session: LoginSession? = initial
        var wasCleared: Boolean = false

        override fun save(session: LoginSession) {
            this.session = session
        }

        override fun read(): LoginSession? = session

        override fun clear() {
            wasCleared = true
            session = null
        }
    }

    private class FakeLoginIntegration(
        private val refreshedSession: LoginSession?,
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
