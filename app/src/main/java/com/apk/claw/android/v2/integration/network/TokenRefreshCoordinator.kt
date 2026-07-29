package com.apk.claw.android.v2.integration.network

import com.apk.claw.android.v2.integration.login.LoginIntegration
import com.apk.claw.android.v2.integration.login.model.LoginSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TokenRefreshCoordinator(
    private val loginIntegration: LoginIntegration,
) {
    private val mutex = Mutex()

    suspend fun refreshIfNeeded(session: LoginSession): LoginSession? {
        return mutex.withLock {
            loginIntegration.refreshSession(session)
        }
    }
}
