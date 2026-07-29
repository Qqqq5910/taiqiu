package com.apk.claw.android.v2.integration.network

import okhttp3.Interceptor
import okhttp3.Response

class AuthHeaderInterceptor(
    private val accessTokenProvider: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = accessTokenProvider().trim()
        val request = if (token.isNotEmpty()) {
            chain.request().newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            chain.request()
        }
        return chain.proceed(request)
    }
}
