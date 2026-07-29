package com.apk.claw.android.ui.splash

import org.junit.Assert.assertEquals
import org.junit.Test

class SplashRouteResolverTest {

    @Test
    fun returnsLogin_whenRestoreTargetIsLogin() {
        assertEquals(SplashRouteTarget.LOGIN, SplashRouteResolver.resolve(SplashRouteTarget.LOGIN))
    }

    @Test
    fun returnsHome_whenRestoreTargetIsHome() {
        assertEquals(SplashRouteTarget.HOME, SplashRouteResolver.resolve(SplashRouteTarget.HOME))
    }
}
