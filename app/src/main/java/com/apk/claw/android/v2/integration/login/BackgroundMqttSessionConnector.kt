package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession

class BackgroundMqttSessionConnector(
    private val sessionStore: LoginSessionStore,
    private val sessionValidator: LoginSessionValidator,
    private val refreshSession: suspend (LoginSession) -> LoginSession?,
    private val onMqttSessionReady: () -> Unit,
    private val onMqttSessionRefreshed: (forceReconnect: Boolean) -> Unit = { onMqttSessionReady() },
    private val onRefreshFailed: (LoginSession) -> Unit,
) {
    suspend fun connectIfLoggedIn() {
        val session = sessionStore.read() ?: return
        if (isReadyForMqtt(session)) {
            onMqttSessionReady()
            return
        }

        val refreshedSession = refreshSession(session)
        if (refreshedSession != null && isReadyForMqtt(refreshedSession)) {
            sessionStore.save(refreshedSession)
            onMqttSessionRefreshed(LoginSessionChangeDetector.shouldForceMqttReconnect(session, refreshedSession))
        } else {
            onRefreshFailed(session)
        }
    }

    private fun isReadyForMqtt(session: LoginSession): Boolean {
        return sessionValidator.isStructurallyValid(session) &&
            session.mqttUsername.isNotBlank() &&
            session.mqttPassword.isNotBlank() &&
            !sessionValidator.needsRefresh(session)
    }
}
