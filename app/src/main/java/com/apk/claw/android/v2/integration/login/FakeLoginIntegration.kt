package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.R
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult

class FakeLoginIntegration(
    private val sessionStore: LoginSessionStore,
) : LoginIntegration {

    override suspend fun sendVerificationCode(phone: String): SendCodeResult {
        return SendCodeResult(success = true)
    }

    override suspend fun login(phone: String, code: String): LoginResult {
        if (code == FAIL_CODE) {
            return LoginResult(success = false, messageResId = R.string.login_invalid_code)
        }
        val session = LoginSession(
            userId = "user_$phone",
            phone = phone,
            accessToken = "access_$phone",
            refreshToken = "refresh_$phone",
            tokenType = "bearer",
            expiresAtMillis = Long.MAX_VALUE,
            sessionId = 1L,
            deviceId = "fake-device-id",
            mqttUsername = "user_$phone",
            mqttPassword = "access_$phone",
        )
        sessionStore.save(session)
        return LoginResult(success = true, session = session)
    }

    override fun readSession(): LoginSession? = sessionStore.read()

    override suspend fun refreshSession(session: LoginSession): LoginSession? = session

    override suspend fun logout() {
        sessionStore.clear()
    }

    override fun clearSession() {
        sessionStore.clear()
    }

    companion object {
        const val FAIL_CODE = "000000"
    }
}
