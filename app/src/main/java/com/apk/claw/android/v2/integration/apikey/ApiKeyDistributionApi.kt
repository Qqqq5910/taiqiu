package com.apk.claw.android.v2.integration.apikey

interface ApiKeyDistributionApi {
    suspend fun distribute(phone: String): DistributedLlmConfig
}
