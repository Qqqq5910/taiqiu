package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundMqttSessionConnectorTest {

    @Test
    fun connectIfLoggedIn_triggersMqtt_whenSessionIsValidAndFresh() = runTest {
        val store = FakeStore(sampleSession(expiresAtMillis = 100_000L))
        var mqttReadyCount = 0
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { error("should not refresh") },
            onMqttSessionReady = { mqttReadyCount++ },
            onRefreshFailed = {},
        )

        connector.connectIfLoggedIn()

        assertEquals(1, mqttReadyCount)
        assertFalse(store.wasCleared)
    }

    @Test
    fun connectIfLoggedIn_refreshesAndTriggersMqtt_whenSessionNeedsRefresh() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 20_000L)
        val store = FakeStore(original)
        var mqttReadyCount = 0
        var mqttRefreshedCount = 0
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { refreshed },
            onMqttSessionReady = { mqttReadyCount++ },
            onMqttSessionRefreshed = { mqttRefreshedCount++ },
            onRefreshFailed = {},
        )

        connector.connectIfLoggedIn()

        assertEquals(refreshed, store.session)
        assertEquals(0, mqttReadyCount)
        assertEquals(1, mqttRefreshedCount)
        assertFalse(store.wasCleared)
    }

    @Test
    fun connectIfLoggedIn_keepsSessionAndSkipsMqtt_whenRefreshFails() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val store = FakeStore(original)
        var mqttReadyCount = 0
        var refreshFailedCount = 0
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { null },
            onMqttSessionReady = { mqttReadyCount++ },
            onRefreshFailed = { refreshFailedCount++ },
        )

        connector.connectIfLoggedIn()

        assertEquals(original, store.session)
        assertEquals(0, mqttReadyCount)
        assertEquals(1, refreshFailedCount)
        assertFalse(store.wasCleared)
    }

    @Test
    fun connectIfLoggedIn_skipsMqtt_whenSessionMissing() = runTest {
        val store = FakeStore(null)
        var mqttReadyCount = 0
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { error("should not refresh") },
            onMqttSessionReady = { mqttReadyCount++ },
            onRefreshFailed = {},
        )

        connector.connectIfLoggedIn()

        assertEquals(0, mqttReadyCount)
        assertFalse(store.wasCleared)
    }

    @Test
    fun connectIfLoggedIn_refreshesAndPassesForceReconnect_whenSessionCredentialsChange() = runTest {
        val original = sampleSession(accessToken = "access_old", mqttPassword = "mqtt_old", expiresAtMillis = 500L)
        val refreshed = sampleSession(accessToken = "access_new", mqttPassword = "mqtt_new", expiresAtMillis = 20_000L)
        val store = FakeStore(original)
        val forceReconnectValues = mutableListOf<Boolean>()
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { refreshed },
            onMqttSessionReady = {},
            onMqttSessionRefreshed = { forceReconnect -> forceReconnectValues += forceReconnect },
            onRefreshFailed = {},
        )

        connector.connectIfLoggedIn()

        assertEquals(listOf(true), forceReconnectValues)
    }

    @Test
    fun connectIfLoggedIn_refreshesWithoutForceReconnect_whenOnlyExpiryChanges() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val refreshed = original.copy(expiresAtMillis = 20_000L)
        val store = FakeStore(original)
        val forceReconnectValues = mutableListOf<Boolean>()
        val connector = BackgroundMqttSessionConnector(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { refreshed },
            onMqttSessionReady = {},
            onMqttSessionRefreshed = { forceReconnect -> forceReconnectValues += forceReconnect },
            onRefreshFailed = {},
        )

        connector.connectIfLoggedIn()

        assertEquals(listOf(false), forceReconnectValues)
    }

    private class FakeStore(
        var session: LoginSession?,
    ) : LoginSessionStore {
        var wasCleared = false
            private set

        override fun save(session: LoginSession) {
            this.session = session
        }

        override fun read(): LoginSession? = session

        override fun clear() {
            wasCleared = true
            session = null
        }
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
