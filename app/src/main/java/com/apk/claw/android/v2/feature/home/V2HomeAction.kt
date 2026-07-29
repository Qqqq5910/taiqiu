package com.apk.claw.android.v2.feature.home

sealed interface V2HomeAction {
    data object Refresh : V2HomeAction
}
