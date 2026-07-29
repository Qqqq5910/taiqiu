package com.apk.claw.android.v2.integration.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

class V2BusinessRetrofitProvider(
    private val apiConfig: V2BusinessApiConfig,
    private val accessTokenProvider: () -> String,
) {
    fun createAnonymousRetrofit(): Retrofit {
        return buildRetrofit(buildBaseClient())
    }

    fun createAuthorizedRetrofit(): Retrofit {
        return buildRetrofit(
            buildBaseClient().newBuilder()
                .addInterceptor(AuthHeaderInterceptor(accessTokenProvider))
                .build()
        )
    }

    private fun buildRetrofit(client: OkHttpClient): Retrofit {
        return Retrofit.Builder()
            .baseUrl(apiConfig.resolveBaseUrl())
            .client(client)
            .addConverterFactory(V2RetrofitFactories.kotlinSerializationConverter)
            .build()
    }

    private fun buildBaseClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY
        }
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(BusinessApiDebugInterceptor())
            .addInterceptor(logging)
            .build()
    }
}
