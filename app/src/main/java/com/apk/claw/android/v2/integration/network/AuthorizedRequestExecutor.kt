package com.apk.claw.android.v2.integration.network

import com.apk.claw.android.v2.integration.login.LoginSessionStore
import com.apk.claw.android.v2.integration.login.LoginSessionValidator

class AuthorizedRequestExecutor(
    private val sessionStore: LoginSessionStore,
    private val sessionValidator: LoginSessionValidator,
    private val tokenRefreshCoordinator: TokenRefreshCoordinator,
) {
    suspend fun <T> execute(block: suspend () -> T): T {
        val initialSession = sessionStore.read() ?: throw V2NetworkException.Unauthorized("Missing session")
        val validSession = ensureFreshSession(initialSession) ?: throw V2NetworkException.Unauthorized("Session refresh failed")
        return try {
            block()
        } catch (error: V2NetworkException.Unauthorized) {
            val refreshed = tokenRefreshCoordinator.refreshIfNeeded(validSession)
            if (refreshed == null || !sessionValidator.isStructurallyValid(refreshed)) {
                sessionStore.clear()
                throw error
            }
            sessionStore.save(refreshed)
            block()
        }
    }

    private suspend fun ensureFreshSession(session: com.apk.claw.android.v2.integration.login.model.LoginSession): com.apk.claw.android.v2.integration.login.model.LoginSession? {
        if (!sessionValidator.needsRefresh(session)) {
            return session
        }
        val refreshed = tokenRefreshCoordinator.refreshIfNeeded(session)
        return if (refreshed != null && sessionValidator.isStructurallyValid(refreshed)) {
            sessionStore.save(refreshed)
            refreshed
        } else {
            sessionStore.clear()
            null
        }
    }
}
