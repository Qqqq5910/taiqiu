package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.R
import com.apk.claw.android.utils.XLog
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeDataDto
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto
import com.apk.claw.android.v2.integration.login.model.LoginSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealSmsLoginIntegrationTest {

    @Before
    fun setUp() {
        XLog.setDEBUG(false)
    }

    @After
    fun tearDown() {
        XLog.setDEBUG(true)
    }

    @Test
    fun sendVerificationCode_usesForceMockFlag_andReturnsSuccess() = runTest {
        val api = FakeSmsAuthApi(sendCodeResult = Result.success(NetworkSendCodeDataDto(channel = "aliyun", developerHint = "hint")))
        val store = InMemoryStore()
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { true },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> },
        )

        val result = integration.sendVerificationCode("13800138000")

        assertTrue(result.success)
        assertEquals(true, api.lastForceMock)
    }

    @Test
    fun login_persistsStructuredSession_whenApiSucceeds() = runTest {
        val api = FakeSmsAuthApi(
            loginResult = Result.success(
                NetworkTokenPayloadDto(
                    accessToken = "access_1",
                    refreshToken = "refresh_1",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 7L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_1",
                )
            )
        )
        val store = InMemoryStore()
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        val result = integration.login(phone = "13800138000", code = "123456")

        assertEquals("access_1", result.session?.accessToken)
        assertEquals("refresh_1", store.session?.refreshToken)
        assertEquals("device_1", store.session?.deviceId)
        assertEquals("user_13800138000", store.session?.mqttUsername)
        assertEquals("access_1", store.session?.mqttPassword)
        assertEquals(1, mqttSessionChangedCount)
    }

    @Test
    fun login_persistsSession_whenLlmApiKeySyncFails() = runTest {
        val api = FakeSmsAuthApi(
            loginResult = Result.success(
                NetworkTokenPayloadDto(
                    accessToken = "access_1",
                    refreshToken = "refresh_1",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 7L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_1",
                )
            )
        )
        val store = InMemoryStore()
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { throw IllegalStateException("sync failed") },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        val result = integration.login(phone = "13800138000", code = "123456")

        assertTrue(result.success)
        assertEquals("access_1", result.session?.accessToken)
        assertEquals("refresh_1", store.session?.refreshToken)
        assertEquals(1, mqttSessionChangedCount)
    }

    @Test
    fun login_mapsInvalidCode_toLocalizedError() = runTest {
        val api = FakeSmsAuthApi(
            loginResult = Result.failure(V2LoginApiFailure.InvalidCode)
        )
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = InMemoryStore(),
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> },
        )

        val result = integration.login(phone = "13800138000", code = "000000")

        assertFalse(result.success)
        assertEquals(R.string.login_invalid_code, result.messageResId)
        assertNull(result.session)
    }

    @Test
    fun refreshSession_replacesPersistedTokens_whenApiSucceeds() = runTest {
        val existing = LoginSession(
            userId = "user_13800138000",
            phone = "13800138000",
            accessToken = "access_old",
            refreshToken = "refresh_old",
            tokenType = "bearer",
            expiresAtMillis = 2_000L,
            sessionId = 7L,
            deviceId = "device_1",
            mqttUsername = "user_13800138000",
            mqttPassword = "access_old",
        )
        val store = InMemoryStore().apply { save(existing) }
        val api = FakeSmsAuthApi(
            refreshResult = Result.success(
                NetworkTokenPayloadDto(
                    accessToken = "access_new",
                    refreshToken = "refresh_new",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 7L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_new",
                )
            )
        )
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        val refreshed = integration.refreshSession(existing)

        assertEquals("access_new", refreshed?.accessToken)
        assertEquals("refresh_new", store.session?.refreshToken)
        assertEquals("user_13800138000", refreshed?.mqttUsername)
        assertEquals("access_new", refreshed?.mqttPassword)
        assertEquals(1, mqttSessionChangedCount)
    }

    @Test
    fun refreshSession_persistsSession_whenLlmApiKeySyncFails() = runTest {
        val existing = LoginSession(
            userId = "user_13800138000",
            phone = "13800138000",
            accessToken = "access_old",
            refreshToken = "refresh_old",
            tokenType = "bearer",
            expiresAtMillis = 2_000L,
            sessionId = 7L,
            deviceId = "device_1",
            mqttUsername = "user_13800138000",
            mqttPassword = "access_old",
        )
        val store = InMemoryStore().apply { save(existing) }
        val api = FakeSmsAuthApi(
            refreshResult = Result.success(
                NetworkTokenPayloadDto(
                    accessToken = "access_new",
                    refreshToken = "refresh_new",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 7L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_new",
                )
            )
        )
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { throw IllegalStateException("sync failed") },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        val refreshed = integration.refreshSession(existing)

        assertEquals("access_new", refreshed?.accessToken)
        assertEquals("refresh_new", store.session?.refreshToken)
        assertEquals(1, mqttSessionChangedCount)
    }

    @Test
    fun logout_callsApiWithPersistedSession_beforeClearingLocalSession() = runTest {
        val store = InMemoryStore().apply {
            save(
                LoginSession(
                    userId = "user_1",
                    phone = "13800138000",
                    accessToken = "access_old",
                    refreshToken = "refresh_old",
                    tokenType = "bearer",
                    expiresAtMillis = 2_000L,
                    sessionId = 7L,
                    deviceId = "device_1",
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_old",
                )
            )
        }
        val api = FakeSmsAuthApi()
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_unused" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        integration.logout()

        assertEquals("refresh_old", api.lastLogoutRefreshToken)
        assertEquals("device_1", api.lastLogoutDeviceId)
        assertNull(store.session)
        assertEquals(1, mqttSessionChangedCount)
    }

    @Test
    fun logout_clearsLocalSession_evenWhenApiFails() = runTest {
        val store = InMemoryStore().apply {
            save(
                LoginSession(
                    userId = "user_1",
                    phone = "13800138000",
                    accessToken = "access_old",
                    refreshToken = "refresh_old",
                    tokenType = "bearer",
                    expiresAtMillis = 2_000L,
                    sessionId = 7L,
                    deviceId = "device_1",
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_old",
                )
            )
        }
        val api = FakeSmsAuthApi(logoutResult = Result.failure(IllegalStateException("boom")))
        var mqttSessionChangedCount = 0
        val integration = RealSmsLoginIntegration(
            api = api,
            sessionStore = store,
            deviceIdProvider = { "device_1" },
            forceMockProvider = { false },
            deviceNameProvider = { "Pixel" },
            currentTimeMillis = { 1_000L },
            syncLlmApiKey = { true },
            onSessionChanged = { _, _ -> mqttSessionChangedCount++ },
        )

        integration.logout()

        assertEquals("refresh_old", api.lastLogoutRefreshToken)
        assertEquals("device_1", api.lastLogoutDeviceId)
        assertNull(store.session)
        assertEquals(1, mqttSessionChangedCount)
    }

    private class InMemoryStore : LoginSessionStore {
        var session: LoginSession? = null

        override fun save(session: LoginSession) {
            this.session = session
        }

        override fun read(): LoginSession? = session

        override fun clear() {
            session = null
        }
    }

    private class FakeSmsAuthApi(
        private val sendCodeResult: Result<NetworkSendCodeDataDto> = Result.success(NetworkSendCodeDataDto(channel = "aliyun", developerHint = null)),
        private val loginResult: Result<NetworkTokenPayloadDto> = Result.failure(IllegalStateException("missing")),
        private val refreshResult: Result<NetworkTokenPayloadDto> = Result.failure(IllegalStateException("missing")),
        private val logoutResult: Result<Unit> = Result.success(Unit),
    ) : SmsAuthApi {
        var lastForceMock: Boolean? = null
        var lastLogoutRefreshToken: String? = null
        var lastLogoutDeviceId: String? = null

        override suspend fun sendCode(phone: String, channel: String?, forceMock: Boolean): NetworkSendCodeDataDto {
            lastForceMock = forceMock
            return sendCodeResult.getOrThrow()
        }

        override suspend fun login(phone: String, code: String, deviceId: String, deviceName: String?, platform: String): NetworkTokenPayloadDto {
            return loginResult.getOrThrow()
        }

        override suspend fun refresh(refreshToken: String, deviceId: String): NetworkTokenPayloadDto {
            return refreshResult.getOrThrow()
        }

        override suspend fun logout(refreshToken: String, deviceId: String) {
            lastLogoutRefreshToken = refreshToken
            lastLogoutDeviceId = deviceId
            logoutResult.getOrThrow()
        }
    }
}
