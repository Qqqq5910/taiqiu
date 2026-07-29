package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.ui.splash.SplashRouteTarget
import com.apk.claw.android.v2.integration.login.model.LoginSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SplashSessionRestorerTest {

    @Test
    fun restore_returnsLogin_whenSessionMissing() = runTest {
        val store = FakeStore(null)
        val restorer = SplashSessionRestorer(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { error("should not refresh") },
        )

        val result = restorer.restore()

        assertEquals(SplashRouteTarget.LOGIN, result.target)
        assertNull(result.session)
    }

    @Test
    fun restore_returnsHome_whenSessionIsValid_andNotNearExpiry() = runTest {
        val session = sampleSession(expiresAtMillis = 100_000L)
        val store = FakeStore(session)
        val restorer = SplashSessionRestorer(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { error("should not refresh") },
        )

        val result = restorer.restore()

        assertEquals(SplashRouteTarget.HOME, result.target)
        assertEquals(session, result.session)
    }

    @Test
    fun restore_refreshesAndSavesSession_whenSessionNeedsRefresh() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 20_000L)
        val store = FakeStore(original)
        val restorer = SplashSessionRestorer(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { refreshed },
        )

        val result = restorer.restore()

        assertEquals(SplashRouteTarget.HOME, result.target)
        assertEquals(refreshed, store.session)
        assertEquals(refreshed, result.session)
    }

    @Test
    fun restore_refreshesAndSavesSession_whenMqttCredentialsMissing() = runTest {
        val original = sampleSession(mqttUsername = "", mqttPassword = "")
        val refreshed = sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 20_000L)
        val store = FakeStore(original)
        val restorer = SplashSessionRestorer(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { refreshed },
        )

        val result = restorer.restore()

        assertEquals(SplashRouteTarget.HOME, result.target)
        assertEquals(refreshed, store.session)
        assertEquals(refreshed, result.session)
    }

    @Test
    fun restore_clearsSession_whenRefreshFails() = runTest {
        val original = sampleSession(expiresAtMillis = 500L)
        val store = FakeStore(original)
        val restorer = SplashSessionRestorer(
            sessionStore = store,
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { null },
        )

        val result = restorer.restore()

        assertEquals(SplashRouteTarget.LOGIN, result.target)
        assertNull(result.session)
        assertTrue(store.wasCleared)
    }

    @Test
    fun startupSync_reinitializesMqtt_whenHomeSessionRecovered() = runTest {
        val restorer = SplashSessionRestorer(
            sessionStore = FakeStore(sampleSession(expiresAtMillis = 500L)),
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { sampleSession(accessToken = "access_2", refreshToken = "refresh_2", expiresAtMillis = 20_000L) },
        )
        var mqttReinitCount = 0
        val startupSync = LoginSessionStartupSync(
            restorer = restorer,
            onMqttSessionReady = { mqttReinitCount++ },
        )

        val result = startupSync.restore()

        assertEquals(SplashRouteTarget.HOME, result.target)
        assertEquals(1, mqttReinitCount)
    }

    @Test
    fun startupSync_skipsMqttReinit_whenLoginRequired() = runTest {
        val restorer = SplashSessionRestorer(
            sessionStore = FakeStore(null),
            sessionValidator = LoginSessionValidator(nowProvider = { 0L }, refreshAheadMillis = 1_000L),
            refreshSession = { error("should not refresh") },
        )
        var mqttReinitCount = 0
        val startupSync = LoginSessionStartupSync(
            restorer = restorer,
            onMqttSessionReady = { mqttReinitCount++ },
        )

        val result = startupSync.restore()

        assertEquals(SplashRouteTarget.LOGIN, result.target)
        assertEquals(0, mqttReinitCount)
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
}
