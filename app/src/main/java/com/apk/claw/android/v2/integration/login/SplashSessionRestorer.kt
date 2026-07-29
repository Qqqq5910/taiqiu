package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.ui.splash.SplashRouteTarget
import com.apk.claw.android.v2.integration.login.model.LoginSession

data class SplashSessionRestoreResult(
    val target: SplashRouteTarget,
    val session: LoginSession?,
)

class SplashSessionRestorer(
    private val sessionStore: LoginSessionStore,
    private val sessionValidator: LoginSessionValidator,
    private val refreshSession: suspend (LoginSession) -> LoginSession?,
) {
    suspend fun restore(): SplashSessionRestoreResult {
        val session = sessionStore.read()
            ?: return SplashSessionRestoreResult(
                target = SplashRouteTarget.LOGIN,
                session = null,
            )

        if (!sessionValidator.isStructurallyValid(session) || session.mqttUsername.isBlank() || session.mqttPassword.isBlank()) {
            val refreshedSession = refreshSession(session)
            return if (refreshedSession != null && sessionValidator.isStructurallyValid(refreshedSession)) {
                sessionStore.save(refreshedSession)
                SplashSessionRestoreResult(
                    target = SplashRouteTarget.HOME,
                    session = refreshedSession,
                )
            } else {
                sessionStore.clear()
                SplashSessionRestoreResult(
                    target = SplashRouteTarget.LOGIN,
                    session = null,
                )
            }
        }

        if (!sessionValidator.needsRefresh(session)) {
            return SplashSessionRestoreResult(
                target = SplashRouteTarget.HOME,
                session = session,
            )
        }

        val refreshedSession = refreshSession(session)
        return if (refreshedSession != null && sessionValidator.isStructurallyValid(refreshedSession)) {
            sessionStore.save(refreshedSession)
            SplashSessionRestoreResult(
                target = SplashRouteTarget.HOME,
                session = refreshedSession,
            )
        } else {
            sessionStore.clear()
            SplashSessionRestoreResult(
                target = SplashRouteTarget.LOGIN,
                session = null,
            )
        }
    }
}
