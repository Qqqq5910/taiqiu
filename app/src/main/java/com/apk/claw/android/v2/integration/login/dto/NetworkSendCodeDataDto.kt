package com.apk.claw.android.v2.integration.login.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NetworkSendCodeDataDto(
    val channel: String,
    @SerialName("developer_hint") val developerHint: String? = null,
)
