package com.apk.claw.android.v2.integration.login.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NetworkSendCodeRequestDto(
    val phone: String,
    val channel: String? = null,
    @SerialName("force_mock") val forceMock: Boolean? = null,
)
