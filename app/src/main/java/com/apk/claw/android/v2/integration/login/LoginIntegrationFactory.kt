package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.v2.integration.login.api.SmsAuthApiService
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.network.V2BusinessApiConfig
import com.apk.claw.android.v2.integration.network.V2BusinessRetrofitProvider

object LoginIntegrationFactory {
    fun create(): LoginIntegration {
        return create { oldSession, newSession ->
            val forceReconnect = if (oldSession != null && newSession != null) {
                LoginSessionChangeDetector.shouldForceMqttReconnect(oldSession, newSession)
            } else {
                true
            }
            ChannelManager.ensureMqttConnectedIfEligible(
                reason = "login_session_changed",
                forceReconnect = forceReconnect,
            )
        }
    }

    fun createForBackgroundSessionRefresh(): LoginIntegration {
        return create(onSessionChanged = { _, _ -> })
    }

    private fun create(onSessionChanged: (oldSession: LoginSession?, newSession: LoginSession?) -> Unit): LoginIntegration {
        val provider = V2BusinessRetrofitProvider(
            apiConfig = V2BusinessApiConfig.fromDefaults(),
            accessTokenProvider = { KVUtils.getLoginToken() },
        )
        val service = provider.createAnonymousRetrofit().create(SmsAuthApiService::class.java)
        return RealSmsLoginIntegration(
            api = RetrofitSmsAuthApi(service),
            sessionStore = KvLoginSessionStore(),
            deviceIdProvider = { DeviceIdProvider.fromSystem().get() },
            forceMockProvider = { KVUtils.isSmsForceMockEnabled() },
            onSessionChanged = onSessionChanged,
        )
    }
}
