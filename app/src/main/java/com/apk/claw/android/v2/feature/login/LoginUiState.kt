package com.apk.claw.android.v2.feature.login

import androidx.annotation.StringRes

data class LoginUiState(
    val phone: String = "",
    val code: String = "",
    val isPhoneValid: Boolean = false,
    val isCodeValid: Boolean = false,
    val canRequestCode: Boolean = false,
    val canLogin: Boolean = false,
    val remainingSeconds: Int = 0,
    val isRequestingCode: Boolean = false,
    val isSubmitting: Boolean = false,
    @param:StringRes val toastMessageResId: Int? = null,
    val loginSucceeded: Boolean = false,
)
