package com.apk.claw.android.v2.integration.apikey.api

import com.apk.claw.android.v2.integration.apikey.dto.NetworkApiKeyDataDto
import com.apk.claw.android.v2.integration.apikey.dto.NetworkApiKeyDistributionRequestDto
import com.apk.claw.android.v2.integration.network.V2ApiEnvelope
import retrofit2.http.Body
import retrofit2.http.POST

interface ApiKeyDistributionApiService {
    @POST("api/keys/distribute")
    suspend fun distribute(@Body request: NetworkApiKeyDistributionRequestDto): V2ApiEnvelope<NetworkApiKeyDataDto>
}
