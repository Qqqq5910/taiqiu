package com.apk.claw.android.v2.integration.apikey

data class DistributedLlmConfig(
    val encryptedApiKey: String,
    val baseUrl: String,
    val modelName: String,
)
