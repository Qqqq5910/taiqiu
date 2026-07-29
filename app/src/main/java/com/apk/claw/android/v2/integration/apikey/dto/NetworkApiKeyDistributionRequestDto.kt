package com.apk.claw.android.v2.integration.apikey.dto

import kotlinx.serialization.Serializable

@Serializable
data class NetworkApiKeyDistributionRequestDto(
    val phone: String,
)
