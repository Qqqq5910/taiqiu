package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.api.SmsAuthApiService
import com.apk.claw.android.v2.integration.login.dto.NetworkLoginRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkLogoutRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkRefreshRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeDataDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto
import com.apk.claw.android.v2.integration.network.V2ApiEnvelope
import com.apk.claw.android.v2.integration.network.V2Json
import kotlinx.serialization.decodeFromString
import retrofit2.HttpException

class RetrofitSmsAuthApi(
    private val service: SmsAuthApiService,
) : SmsAuthApi {
    override suspend fun sendCode(phone: String, channel: String?, forceMock: Boolean): NetworkSendCodeDataDto {
        return execute {
            service.sendCode(
                NetworkSendCodeRequestDto(
                    phone = phone,
                    channel = channel,
                    forceMock = forceMock,
                )
            ).requireData()
        }
    }

    override suspend fun login(
        phone: String,
        code: String,
        deviceId: String,
        deviceName: String?,
        platform: String,
    ): NetworkTokenPayloadDto {
        return execute {
            service.login(
                NetworkLoginRequestDto(
                    phone = phone,
                    code = code,
                    deviceId = deviceId,
                    deviceName = deviceName,
                    platform = platform,
                )
            ).requireData()
        }
    }

    override suspend fun refresh(refreshToken: String, deviceId: String): NetworkTokenPayloadDto {
        return execute {
            service.refresh(
                NetworkRefreshRequestDto(
                    refreshToken = refreshToken,
                    deviceId = deviceId,
                )
            ).requireData()
        }
    }

    override suspend fun logout(refreshToken: String, deviceId: String) {
        execute {
            service.logout(
                NetworkLogoutRequestDto(
                    refreshToken = refreshToken,
                    deviceId = deviceId,
                )
            ).requireSuccess()
        }
    }

    private suspend fun <T> execute(block: suspend () -> T): T {
        return try {
            block()
        } catch (httpException: HttpException) {
            throw httpException.toApiFailure()
        }
    }

    private fun <T> V2ApiEnvelope<T>.requireData(): T {
        requireSuccess()
        return data ?: throw V2LoginApiFailure.Unknown("Response data is missing")
    }

    private fun <T> V2ApiEnvelope<T>.requireSuccess() {
        if (isSuccessful()) return
        throw message.toApiFailure(code)
    }

    private fun HttpException.toApiFailure(): Throwable {
        val rawBody = response()?.errorBody()?.string().orEmpty()
        val envelope = runCatching {
            V2Json.default.decodeFromString<V2ApiEnvelope<Unit>>(rawBody)
        }.getOrNull()
        return if (envelope != null) {
            envelope.message.toApiFailure(envelope.code)
        } else {
            V2LoginApiFailure.Unknown(message())
        }
    }

    private fun String.toApiFailure(code: Int): Throwable {
        return when (code) {
            400 -> when (this) {
                V2LoginApiFailure.InvalidCode.message -> V2LoginApiFailure.InvalidCode
                else -> V2LoginApiFailure.Unknown(this)
            }
            401 -> when (this) {
                V2LoginApiFailure.InvalidRefreshToken.message -> V2LoginApiFailure.InvalidRefreshToken
                V2LoginApiFailure.SessionRevoked.message -> V2LoginApiFailure.SessionRevoked
                V2LoginApiFailure.RefreshExpired.message -> V2LoginApiFailure.RefreshExpired
                else -> V2LoginApiFailure.Unknown(this)
            }
            403 -> V2LoginApiFailure.AccountDeactivated
            422 -> V2LoginApiFailure.ValidationFailed
            429 -> when {
                contains("1分钟内") -> V2LoginApiFailure.RateLimitedMinute
                contains("24小时") -> V2LoginApiFailure.RateLimitedDaily
                contains("IP") -> V2LoginApiFailure.RateLimitedIp
                else -> V2LoginApiFailure.Unknown(this)
            }
            else -> V2LoginApiFailure.Unknown(this)
        }
    }
}
