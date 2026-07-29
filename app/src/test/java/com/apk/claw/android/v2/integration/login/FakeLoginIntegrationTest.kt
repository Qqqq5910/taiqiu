package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.R
import com.apk.claw.android.v2.integration.login.model.LoginSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FakeLoginIntegrationTest {

    @Test
    fun sendVerificationCode_returnsSuccess_forValidPhone() = runTest {
        val store = InMemoryLoginSessionStore()
        val integration = FakeLoginIntegration(sessionStore = store)

        val result = integration.sendVerificationCode("13800138000")

        assertTrue(result.success)
        assertNull(result.messageResId)
    }

    @Test
    fun login_returnsFailure_forCode000000_andDoesNotPersistSession() = runTest {
        val store = InMemoryLoginSessionStore()
        val integration = FakeLoginIntegration(sessionStore = store)

        val result = integration.login(phone = "13800138000", code = "000000")

        assertFalse(result.success)
        assertEquals(R.string.login_invalid_code, result.messageResId)
        assertNull(store.session)
    }

    @Test
    fun login_returnsSession_andPersistsIt_whenCodeIsValid() = runTest {
        val store = InMemoryLoginSessionStore()
        val integration = FakeLoginIntegration(sessionStore = store)

        val result = integration.login(phone = "13800138000", code = "123456")

        assertTrue(result.success)
        assertEquals("13800138000", result.session?.phone)
        assertEquals("13800138000", store.session?.phone)
    }

    @Test
    fun clearSession_removesPersistedSession() {
        val store = InMemoryLoginSessionStore().apply {
            save(
                LoginSession(
                    userId = "user_1",
                    phone = "13800138000",
                    accessToken = "access_1",
                    refreshToken = "refresh_1",
                    tokenType = "bearer",
                    expiresAtMillis = Long.MAX_VALUE,
                    sessionId = 1L,
                    deviceId = "test-device",
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_1",
                )
            )
        }
        val integration = FakeLoginIntegration(sessionStore = store)

        integration.clearSession()

        assertNull(store.session)
    }

    private class InMemoryLoginSessionStore : LoginSessionStore {
        var session: LoginSession? = null

        override fun save(session: LoginSession) {
            this.session = session
        }

        override fun read(): LoginSession? = session

        override fun clear() {
            session = null
        }
    }
}
