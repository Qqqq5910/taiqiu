package com.apk.claw.android.v2.integration.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.TimeUnit

class BusinessApiDebugInterceptorTest {

    @Test
    fun intercept_logsCurlAndResponseBody() {
        val messages = mutableListOf<String>()
        val interceptor = BusinessApiDebugInterceptor { messages += it }
        val request = Request.Builder()
            .url("http://192.168.5.251:7000/api/sms/send")
            .post("{\"phone\":\"13800138000\",\"force_mock\":true}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val chain = RecordingChain(
            request = request,
            response = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{\"code\":200,\"message\":\"ok\"}".toResponseBody("application/json; charset=utf-8".toMediaType()))
                .build(),
        )

        interceptor.intercept(chain)

        assertTrue(messages.any { it.contains("--> POST http://192.168.5.251:7000/api/sms/send") })
        assertTrue(messages.any { it.contains("\"phone\":\"13800138000\"") })
        assertTrue(messages.any { it.contains("curl") && it.contains("/api/sms/send") })
        assertTrue(messages.any { it.contains("<-- 200 OK") })
        assertTrue(messages.any { it.contains("\"message\":\"ok\"") })
    }

    @Test
    fun intercept_logsFailureWhenConnectionThrows() {
        val messages = mutableListOf<String>()
        val interceptor = BusinessApiDebugInterceptor { messages += it }
        val request = Request.Builder()
            .url("http://192.168.5.251:7000/api/sms/send")
            .post("{\"phone\":\"13800138000\"}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val chain = ThrowingChain(request, ConnectException("Failed to connect"))

        try {
            interceptor.intercept(chain)
        } catch (error: IOException) {
            assertEquals("Failed to connect", error.message)
        }

        assertTrue(messages.any { it.contains("--> POST http://192.168.5.251:7000/api/sms/send") })
        assertTrue(messages.any { it.contains("<-- HTTP FAILED") })
        assertTrue(messages.any { it.contains("Failed to connect") })
    }

    private class RecordingChain(
        private val request: Request,
        private val response: Response,
    ) : Interceptor.Chain {
        override fun request(): Request = request
        override fun proceed(request: Request): Response = response
        override fun connection() = null
        override fun call() = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 0
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 0
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    private class ThrowingChain(
        private val request: Request,
        private val error: IOException,
    ) : Interceptor.Chain {
        override fun request(): Request = request
        override fun proceed(request: Request): Response = throw error
        override fun connection() = null
        override fun call() = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 0
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 0
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 0
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }
}
