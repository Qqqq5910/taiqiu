package com.apk.claw.android.v2.integration.login.model

import androidx.annotation.StringRes

data class LoginResult(
    val success: Boolean,
    @param:StringRes val messageResId: Int? = null,
    val session: LoginSession? = null,
)
