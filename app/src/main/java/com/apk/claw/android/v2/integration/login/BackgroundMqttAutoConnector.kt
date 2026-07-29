package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.utils.XLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

object BackgroundMqttAutoConnector {
    private const val TAG = "BackgroundMqttAutoConnector"

    private val lock = Any()
    private var isConnectInProgress = false

    fun connectIfLoginSessionReady(
        scope: CoroutineScope,
        reason: String,
        connectFreshSession: Boolean = true,
    ) {
        val shouldStart = synchronized(lock) {
            if (isConnectInProgress) {
                false
            } else {
                isConnectInProgress = true
                true
            }
        }
        if (!shouldStart) {
            return
        }
        scope.launch {
            try {
                val loginIntegration = LoginIntegrationFactory.createForBackgroundSessionRefresh()
                val connector = BackgroundMqttSessionConnector(
                    sessionStore = KvLoginSessionStore(),
                    sessionValidator = LoginSessionValidator(),
                    refreshSession = { session -> loginIntegration.refreshSession(session) },
                    onMqttSessionReady = {
                        if (connectFreshSession) {
                            ChannelManager.ensureMqttConnectedIfEligible("background_session_ready")
                        }
                    },
                    onMqttSessionRefreshed = { forceReconnect ->
                        ChannelManager.ensureMqttConnectedIfEligible(
                            reason = "background_session_refreshed",
                            forceReconnect = forceReconnect,
                        )
                    },
                    onRefreshFailed = { session ->
                        XLog.w(TAG, "Background login session refresh failed; keep session for retry, reason=$reason, phone=${session.phone}")
                    },
                )
                connector.connectIfLoggedIn()
            } catch (error: Exception) {
                XLog.w(TAG, "Background MQTT session connect failed; will retry later, reason=$reason", error)
            } finally {
                synchronized(lock) {
                    isConnectInProgress = false
                }
            }
        }
    }

    internal fun resetForTest() {
        synchronized(lock) {
            isConnectInProgress = false
        }
    }
}
