package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeDataDto
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto

interface SmsAuthApi {
    suspend fun sendCode(phone: String, channel: String?, forceMock: Boolean): NetworkSendCodeDataDto
    suspend fun login(phone: String, code: String, deviceId: String, deviceName: String?, platform: String): NetworkTokenPayloadDto
    suspend fun refresh(refreshToken: String, deviceId: String): NetworkTokenPayloadDto
    suspend fun logout(refreshToken: String, deviceId: String)
}
