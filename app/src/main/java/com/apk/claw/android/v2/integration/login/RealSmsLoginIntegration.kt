package com.apk.claw.android.v2.integration.login

import android.os.Build
import com.apk.claw.android.R
import com.apk.claw.android.utils.XLog
import com.apk.claw.android.v2.integration.apikey.LlmApiKeySync
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult

class RealSmsLoginIntegration(
    private val api: SmsAuthApi,
    private val sessionStore: LoginSessionStore,
    private val deviceIdProvider: () -> String,
    private val forceMockProvider: () -> Boolean,
    private val deviceNameProvider: () -> String? = { Build.MODEL },
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
    private val syncLlmApiKey: suspend (LoginSession) -> Boolean = { LlmApiKeySync.syncForPhone(it.phone) },
    private val onSessionChanged: (oldSession: LoginSession?, newSession: LoginSession?) -> Unit = { _, _ -> },
) : LoginIntegration {

    override suspend fun sendVerificationCode(phone: String): SendCodeResult {
        return runCatching {
            api.sendCode(
                phone = phone,
                channel = null,
                forceMock = forceMockProvider(),
            )
            SendCodeResult(success = true)
        }.getOrElse { throwable ->
            SendCodeResult(success = false, messageResId = throwable.toSendCodeMessageRes())
        }
    }

    override suspend fun login(phone: String, code: String): LoginResult {
        val session = runCatching {
            api.login(
                phone = phone,
                code = code,
                deviceId = deviceIdProvider(),
                deviceName = deviceNameProvider(),
                platform = PLATFORM_ANDROID,
            ).toSession(deviceId = deviceIdProvider())
        }.getOrElse { throwable ->
            return LoginResult(success = false, messageResId = throwable.toLoginMessageRes())
        }
        val previousSession = sessionStore.read()
        sessionStore.save(session)
        onSessionChanged(previousSession, session)
        syncLlmApiKeyBestEffort(session)
        return LoginResult(success = true, session = session)
    }

    override fun readSession(): LoginSession? = sessionStore.read()

    override suspend fun refreshSession(session: LoginSession): LoginSession? {
        val refreshed = runCatching {
            api.refresh(
                refreshToken = session.refreshToken,
                deviceId = session.deviceId,
            ).toSession(deviceId = session.deviceId)
        }.getOrNull() ?: return null
        val previousSession = sessionStore.read()
        sessionStore.save(refreshed)
        onSessionChanged(previousSession, refreshed)
        syncLlmApiKeyBestEffort(refreshed)
        return refreshed
    }

    private suspend fun syncLlmApiKeyBestEffort(session: LoginSession) {
        val synced = runCatching { syncLlmApiKey(session) }
            .getOrElse { error ->
                XLog.w(TAG, "LLM API key sync failed after session became valid", error)
                false
            }
        if (!synced) {
            XLog.w(TAG, "LLM API key is not ready; continue with logged-in session")
        }
    }

    override suspend fun logout() {
        val session = sessionStore.read()
        runCatching {
            if (session != null) {
                api.logout(
                    refreshToken = session.refreshToken,
                    deviceId = session.deviceId,
                )
            }
        }
        sessionStore.clear()
        onSessionChanged(session, null)
    }

    override fun clearSession() {
        val session = sessionStore.read()
        sessionStore.clear()
        onSessionChanged(session, null)
    }

    private fun NetworkTokenPayloadDto.toSession(deviceId: String): LoginSession {
        return LoginSession(
            userId = "user_$phone",
            phone = phone,
            accessToken = accessToken,
            refreshToken = refreshToken,
            tokenType = tokenType,
            expiresAtMillis = currentTimeMillis() + expiresIn * 1000L,
            sessionId = sessionId,
            deviceId = deviceId,
            mqttUsername = mqttUsername,
            mqttPassword = mqttPassword,
        )
    }

    private fun Throwable.toSendCodeMessageRes(): Int {
        return when (this) {
            V2LoginApiFailure.RateLimitedMinute,
            V2LoginApiFailure.RateLimitedDaily,
            V2LoginApiFailure.RateLimitedIp,
            -> R.string.login_send_code_too_frequent
            else -> R.string.login_send_code_failed
        }
    }

    private fun Throwable.toLoginMessageRes(): Int {
        return when (this) {
            V2LoginApiFailure.InvalidCode -> R.string.login_invalid_code
            V2LoginApiFailure.AccountDeactivated -> R.string.login_account_deactivated
            V2LoginApiFailure.InvalidRefreshToken,
            V2LoginApiFailure.SessionRevoked,
            V2LoginApiFailure.RefreshExpired,
            -> R.string.login_session_expired
            else -> R.string.login_failed
        }
    }

    companion object {
        private const val TAG = "RealSmsLogin"
        private const val PLATFORM_ANDROID = "android"
    }
}
