package com.apk.claw.android.v2.integration.network

import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Converter
import retrofit2.converter.kotlinx.serialization.asConverterFactory

object V2RetrofitFactories {
    private val jsonContentType = "application/json; charset=utf-8".toMediaType()

    val kotlinSerializationConverter: Converter.Factory =
        V2Json.default.asConverterFactory(jsonContentType)
}
