package com.apk.claw.android.ui.splash

enum class SplashRouteTarget {
    LOGIN,
    HOME,
}

object SplashRouteResolver {
    fun resolve(target: SplashRouteTarget): SplashRouteTarget = target
}
