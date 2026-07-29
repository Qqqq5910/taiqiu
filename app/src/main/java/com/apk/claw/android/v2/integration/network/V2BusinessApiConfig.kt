package com.apk.claw.android.v2.integration.network

import com.apk.claw.android.DefaultConfig
import com.apk.claw.android.utils.KVUtils

class V2BusinessApiConfig(
    private val defaultBaseUrl: String,
    private val overrideBaseUrlProvider: () -> String,
) {
    fun resolveBaseUrl(): String {
        val override = overrideBaseUrlProvider().trim()
        val source = if (override.isNotEmpty()) override else defaultBaseUrl.trim()
        return if (source.endsWith('/')) source else "$source/"
    }

    companion object {
        fun fromDefaults(): V2BusinessApiConfig {
            return V2BusinessApiConfig(
                defaultBaseUrl = DefaultConfig.BUSINESS_API_BASE_URL,
                overrideBaseUrlProvider = { KVUtils.getBusinessApiBaseUrl() },
            )
        }
    }
}
