package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.api.SmsAuthApiService
import com.apk.claw.android.v2.integration.login.dto.NetworkLoginRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkLogoutRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkRefreshRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeDataDto
import com.apk.claw.android.v2.integration.login.dto.NetworkSendCodeRequestDto
import com.apk.claw.android.v2.integration.login.dto.NetworkTokenPayloadDto
import com.apk.claw.android.v2.integration.network.V2ApiEnvelope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class RetrofitSmsAuthApiTest {

    @Test
    fun login_mapsHttp400Envelope_toInvalidCodeFailure() = runTest {
        val api = RetrofitSmsAuthApi(
            service = FakeService(
                loginBlock = {
                    throw httpException(
                        code = 400,
                        body = """
                            {
                              "code": 400,
                              "message": "Invalid or expired SMS verification code.",
                              "data": null,
                              "timestamp": 1781578657805,
                              "success": false
                            }
                        """.trimIndent(),
                    )
                }
            )
        )

        try {
            api.login("13800138000", "000000", "device_1", "Pixel", "android")
            fail("Expected V2LoginApiFailure.InvalidCode")
        } catch (error: Throwable) {
            assertEquals(V2LoginApiFailure.InvalidCode, error)
        }
    }

    @Test
    fun sendCode_mapsHttp429Envelope_toRateLimitedFailure() = runTest {
        val api = RetrofitSmsAuthApi(
            service = FakeService(
                sendCodeBlock = {
                    throw httpException(
                        code = 429,
                        body = """
                            {
                              "code": 429,
                              "message": "同一手机号1分钟内只能发送1条验证码，请稍后再试。",
                              "data": null,
                              "timestamp": 1781578657805,
                              "success": false
                            }
                        """.trimIndent(),
                    )
                }
            )
        )

        try {
            api.sendCode("13800138000", null, true)
            fail("Expected V2LoginApiFailure.RateLimitedMinute")
        } catch (error: Throwable) {
            assertEquals(V2LoginApiFailure.RateLimitedMinute, error)
        }
    }

    @Test
    fun refresh_mapsHttp401Envelope_toRefreshExpiredFailure() = runTest {
        val api = RetrofitSmsAuthApi(
            service = FakeService(
                refreshBlock = {
                    throw httpException(
                        code = 401,
                        body = """
                            {
                              "code": 401,
                              "message": "Refresh token has expired.",
                              "data": null,
                              "timestamp": 1781578657805,
                              "success": false
                            }
                        """.trimIndent(),
                    )
                }
            )
        )

        try {
            api.refresh("refresh_old", "device_1")
            fail("Expected V2LoginApiFailure.RefreshExpired")
        } catch (error: Throwable) {
            assertEquals(V2LoginApiFailure.RefreshExpired, error)
        }
    }

    private fun httpException(code: Int, body: String): HttpException {
        return HttpException(
            Response.error<Any>(
                code,
                body.toResponseBody("application/json".toMediaType()),
            )
        )
    }

    private class FakeService(
        private val sendCodeBlock: suspend () -> V2ApiEnvelope<NetworkSendCodeDataDto> = {
            V2ApiEnvelope(200, "ok", NetworkSendCodeDataDto(channel = "aliyun"), 1L, true)
        },
        private val loginBlock: suspend () -> V2ApiEnvelope<NetworkTokenPayloadDto> = {
            V2ApiEnvelope(
                200,
                "ok",
                NetworkTokenPayloadDto(
                    accessToken = "access_1",
                    refreshToken = "refresh_1",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 1L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_1",
                ),
                1L,
                true,
            )
        },
        private val refreshBlock: suspend () -> V2ApiEnvelope<NetworkTokenPayloadDto> = {
            V2ApiEnvelope(
                200,
                "ok",
                NetworkTokenPayloadDto(
                    accessToken = "access_2",
                    refreshToken = "refresh_2",
                    tokenType = "bearer",
                    expiresIn = 604800,
                    phone = "13800138000",
                    sessionId = 1L,
                    mqttUsername = "user_13800138000",
                    mqttPassword = "access_2",
                ),
                1L,
                true,
            )
        },
        private val logoutBlock: suspend () -> V2ApiEnvelope<Unit> = {
            V2ApiEnvelope(200, "ok", null, 1L, true)
        },
    ) : SmsAuthApiService {
        override suspend fun sendCode(request: NetworkSendCodeRequestDto): V2ApiEnvelope<NetworkSendCodeDataDto> = sendCodeBlock()
        override suspend fun login(request: NetworkLoginRequestDto): V2ApiEnvelope<NetworkTokenPayloadDto> = loginBlock()
        override suspend fun refresh(request: NetworkRefreshRequestDto): V2ApiEnvelope<NetworkTokenPayloadDto> = refreshBlock()
        override suspend fun logout(request: NetworkLogoutRequestDto): V2ApiEnvelope<Unit> = logoutBlock()
    }
}
