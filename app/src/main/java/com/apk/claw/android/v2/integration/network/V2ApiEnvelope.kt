package com.apk.claw.android.v2.integration.network

import kotlinx.serialization.Serializable

@Serializable
data class V2ApiEnvelope<T>(
    val code: Int,
    val message: String,
    val data: T? = null,
    val timestamp: Long,
    val success: Boolean,
) {
    fun isSuccessful(): Boolean = success && code in 200..299
}
