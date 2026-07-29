package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.v2.integration.login.model.LoginSession

class KvLoginSessionStore : LoginSessionStore {
    override fun save(session: LoginSession) {
        KVUtils.saveLoginSession(
            userId = session.userId,
            phone = session.phone,
            accessToken = session.accessToken,
            refreshToken = session.refreshToken,
            tokenType = session.tokenType,
            expiresAtMillis = session.expiresAtMillis,
            sessionId = session.sessionId,
            deviceId = session.deviceId,
            mqttUsername = session.mqttUsername,
            mqttPassword = session.mqttPassword,
        )
    }

    override fun read(): LoginSession? {
        return KVUtils.readLoginSession()
    }

    override fun clear() {
        KVUtils.clearLoginSession()
    }
}
