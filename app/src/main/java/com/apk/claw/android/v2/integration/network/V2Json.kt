package com.apk.claw.android.v2.integration.network

import kotlinx.serialization.json.Json

object V2Json {
    val default: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }
}
