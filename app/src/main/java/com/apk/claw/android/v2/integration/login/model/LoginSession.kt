package com.apk.claw.android.v2.integration.login.model

data class LoginSession(
    val userId: String,
    val phone: String,
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresAtMillis: Long,
    val sessionId: Long,
    val deviceId: String,
    val mqttUsername: String,
    val mqttPassword: String,
)
