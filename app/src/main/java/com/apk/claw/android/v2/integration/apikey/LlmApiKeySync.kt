package com.apk.claw.android.v2.integration.apikey

import com.apk.claw.android.DefaultConfig
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.utils.XLog
import com.apk.claw.android.v2.integration.apikey.api.ApiKeyDistributionApiService
import com.apk.claw.android.v2.integration.network.V2BusinessApiConfig
import com.apk.claw.android.v2.integration.network.V2BusinessRetrofitProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LlmApiKeySync {
    private const val TAG = "LlmApiKeySync"

    suspend fun syncForLoggedInPhone(): Boolean {
        val phone = KVUtils.getLoginPhone().trim()
        if (phone.isBlank()) {
            XLog.w(TAG, "Skip API key sync: login phone is empty")
            return false
        }
        return syncForPhone(phone)
    }

    suspend fun syncForPhone(phone: String): Boolean = withContext(Dispatchers.IO) {
        val normalizedPhone = phone.trim()
        if (normalizedPhone.isBlank()) {
            XLog.w(TAG, "Skip API key sync: phone is empty")
            return@withContext false
        }

        if (shouldKeepLocalLlmConfig()) {
            XLog.i(TAG, "Keep local LLM config; skip remote API key distribution")
            return@withContext true
        }

        runCatching {
            val distributedConfig = createApi().distribute(normalizedPhone)
            val apiKey = LlmApiKeyCipher.decrypt(
                encryptedApiKey = distributedConfig.encryptedApiKey,
                sharedSecret = DefaultConfig.LLM_KEY_ENCRYPTION_SECRET,
            )
            KVUtils.setLlmApiKey(apiKey)
            KVUtils.setLlmBaseUrl(distributedConfig.baseUrl)
            KVUtils.setLlmModelName(distributedConfig.modelName)
            true
        }.getOrElse { error ->
            XLog.e(TAG, "Failed to sync LLM API key for phone=$normalizedPhone", error)
            false
        }
    }

    private fun shouldKeepLocalLlmConfig(): Boolean {
        val apiKey = KVUtils.getLlmApiKey().trim()
        val baseUrl = KVUtils.getLlmBaseUrl().trim()
        val modelName = KVUtils.getLlmModelName().trim()
        return apiKey.isNotEmpty() &&
            baseUrl.equals(DefaultConfig.LLM_BASE_URL, ignoreCase = true) &&
            modelName.equals(DefaultConfig.LLM_MODEL_NAME, ignoreCase = true)
    }

    private fun createApi(): ApiKeyDistributionApi {
        val provider = V2BusinessRetrofitProvider(
            apiConfig = V2BusinessApiConfig.fromDefaults(),
            accessTokenProvider = { KVUtils.getLoginToken() },
        )
        val service = provider.createAnonymousRetrofit().create(ApiKeyDistributionApiService::class.java)
        return RetrofitApiKeyDistributionApi(service)
    }

    private fun mask(value: String): String {
        if (value.length <= 8) return "****"
        return value.take(4) + "****" + value.takeLast(4)
    }
}
