package com.apk.claw.android.v2.feature.login

import kotlinx.serialization.Serializable

@Serializable
data class LoginDestination(
    val source: String = "launcher",
)
