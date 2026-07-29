package com.apk.claw.android.v2.integration.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class AuthHeaderInterceptorTest {

    @Test
    fun intercept_addsBearerHeader_whenTokenExists() {
        val interceptor = AuthHeaderInterceptor { "token_123" }
        val request = Request.Builder().url("https://example.com/profile").build()
        val chain = RecordingChain(request)

        interceptor.intercept(chain)

        assertEquals("Bearer token_123", chain.proceededRequest.header("Authorization"))
    }

    @Test
    fun intercept_skipsBearerHeader_whenTokenBlank() {
        val interceptor = AuthHeaderInterceptor { "   " }
        val request = Request.Builder().url("https://example.com/profile").build()
        val chain = RecordingChain(request)

        interceptor.intercept(chain)

        assertNull(chain.proceededRequest.header("Authorization"))
    }

    private class RecordingChain(
        private val initialRequest: Request,
    ) : Interceptor.Chain {
        lateinit var proceededRequest: Request

        override fun request(): Request = initialRequest

        override fun proceed(request: Request): Response {
            proceededRequest = request
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody())
                .build()
        }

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
