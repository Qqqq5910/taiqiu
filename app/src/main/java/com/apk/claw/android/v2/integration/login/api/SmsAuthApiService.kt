package com.apk.claw.android.v2.integration.login.api

import com.apk.claw.android.v2.integration.login.dto.NetworkLoginRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkLogoutRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkRefreshRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeDataDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto
import com.apk.claw.android.v2.integration.network.V2ApiEnvelope
import retrofit2.http.Body
import retrofit2.http.POST

interface SmsAuthApiService {
    @POST("api/sms/send")
    suspend fun sendCode(@Body request: NetworkSendCodeRequestDto): V2ApiEnvelope<NetworkSendCodeDataDto>

    @POST("api/sms/login")
    suspend fun login(@Body request: NetworkLoginRequestDto): V2ApiEnvelope<NetworkTokenPayloadDto>

    @POST("api/sms/refresh")
    suspend fun refresh(@Body request: NetworkRefreshRequestDto): V2ApiEnvelope<NetworkTokenPayloadDto>

    @POST("api/sms/logout")
    suspend fun logout(@Body request: NetworkLogoutRequestDto): V2ApiEnvelope<Unit>
}
