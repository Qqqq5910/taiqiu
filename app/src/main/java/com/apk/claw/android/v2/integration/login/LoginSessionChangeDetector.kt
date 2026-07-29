package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession

object LoginSessionChangeDetector {
    fun shouldForceMqttReconnect(oldSession: LoginSession, newSession: LoginSession): Boolean {
        return oldSession.accessToken != newSession.accessToken ||
            oldSession.refreshToken != newSession.refreshToken ||
            oldSession.mqttUsername != newSession.mqttUsername ||
            oldSession.mqttPassword != newSession.mqttPassword
    }
}
