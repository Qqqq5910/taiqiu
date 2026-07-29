package com.apk.claw.android.v2.integration.login.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NetworkTokenPayloadDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Long,
    val phone: String,
    @SerialName("session_id") val sessionId: Long,
    @SerialName("mqtt_username") val mqttUsername: String,
    @SerialName("mqtt_password") val mqttPassword: String,
)
