package com.apk.claw.android.v2.feature.login

sealed interface LoginAction {
    data class PhoneChanged(val value: String) : LoginAction
    data class CodeChanged(val value: String) : LoginAction
    data object RequestCode : LoginAction
    data object Login : LoginAction
    data object ToastDismissed : LoginAction
}
