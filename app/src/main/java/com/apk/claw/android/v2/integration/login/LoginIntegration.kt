package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult

interface LoginIntegration {
    suspend fun sendVerificationCode(phone: String): SendCodeResult
    suspend fun login(phone: String, code: String): LoginResult
    fun readSession(): LoginSession?
    suspend fun refreshSession(session: LoginSession): LoginSession?
    suspend fun logout()
    fun clearSession()
}
