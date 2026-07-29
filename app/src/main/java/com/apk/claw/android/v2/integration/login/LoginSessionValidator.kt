package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession

class LoginSessionValidator(
    private val nowProvider: () -> Long = System::currentTimeMillis,
    private val refreshAheadMillis: Long = DEFAULT_REFRESH_AHEAD_MILLIS,
) {
    fun isStructurallyValid(session: LoginSession): Boolean {
        return session.userId.isNotBlank() &&
            session.phone.isNotBlank() &&
            session.accessToken.isNotBlank() &&
            session.refreshToken.isNotBlank() &&
            session.tokenType.isNotBlank() &&
            session.sessionId > 0L &&
            session.deviceId.isNotBlank() &&
            session.expiresAtMillis > 0L &&
            session.mqttUsername.isNotBlank() &&
            session.mqttPassword.isNotBlank()
    }

    fun needsRefresh(session: LoginSession): Boolean {
        return session.expiresAtMillis - nowProvider() <= refreshAheadMillis
    }

    companion object {
        const val DEFAULT_REFRESH_AHEAD_MILLIS: Long = 24L * 60L * 60L * 1000L
    }
}
