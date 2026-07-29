package com.apk.claw.android.v2.integration.apikey

import com.apk.claw.android.v2.integration.apikey.api.ApiKeyDistributionApiService
import com.apk.claw.android.v2.integration.apikey.dto.NetworkApiKeyDataDto
import com.apk.claw.android.v2.integration.apikey.dto.NetworkApiKeyDistributionRequestDto
import com.apk.claw.android.v2.integration.network.V2ApiEnvelope
import com.apk.claw.android.v2.integration.network.V2Json
import kotlinx.serialization.decodeFromString
import retrofit2.HttpException

class RetrofitApiKeyDistributionApi(
    private val service: ApiKeyDistributionApiService,
) : ApiKeyDistributionApi {
    override suspend fun distribute(phone: String): DistributedLlmConfig {
        return execute {
            service.distribute(NetworkApiKeyDistributionRequestDto(phone)).requireConfig()
        }
    }

    private suspend fun <T> execute(block: suspend () -> T): T {
        return try {
            block()
        } catch (httpException: HttpException) {
            throw httpException.toApiFailure()
        }
    }

    private fun V2ApiEnvelope<NetworkApiKeyDataDto>.requireConfig(): DistributedLlmConfig {
        requireSuccess()
        val payload = data ?: throw ApiKeyDistributionFailure.Unknown("LLM config is missing")
        return DistributedLlmConfig(
            encryptedApiKey = payload.apiKey.takeIf { it.isNotBlank() }
                ?: throw ApiKeyDistributionFailure.Unknown("API key is missing"),
            baseUrl = payload.baseUrl.takeIf { it.isNotBlank() }
                ?: throw ApiKeyDistributionFailure.Unknown("Base URL is missing"),
            modelName = payload.model.takeIf { it.isNotBlank() }
                ?: throw ApiKeyDistributionFailure.Unknown("Model is missing"),
        )
    }

    private fun <T> V2ApiEnvelope<T>.requireSuccess() {
        if (isSuccessful()) return
        throw message.toApiFailure(code)
    }

    private fun HttpException.toApiFailure(): Throwable {
        val rawBody = response()?.errorBody()?.string().orEmpty()
        val envelope = runCatching {
            V2Json.default.decodeFromString<V2ApiEnvelope<Unit>>(rawBody)
        }.getOrNull()
        return if (envelope != null) {
            envelope.message.toApiFailure(envelope.code)
        } else {
            ApiKeyDistributionFailure.Unknown(message())
        }
    }

    private fun String.toApiFailure(code: Int): Throwable {
        return when (code) {
            400, 422 -> ApiKeyDistributionFailure.ValidationFailed(this)
            403 -> ApiKeyDistributionFailure.AccountDeactivated(this)
            404 -> ApiKeyDistributionFailure.UserNotFound(this)
            500 -> ApiKeyDistributionFailure.ServerMisconfigured(this)
            else -> ApiKeyDistributionFailure.Unknown(this)
        }
    }
}
