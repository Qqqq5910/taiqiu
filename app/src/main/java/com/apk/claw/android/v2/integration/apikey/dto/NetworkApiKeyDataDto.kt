package com.apk.claw.android.v2.integration.apikey.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NetworkApiKeyDataDto(
    @SerialName("base_url")
    val baseUrl: String,
    val model: String,
    @SerialName("api_key")
    val apiKey: String,
)
