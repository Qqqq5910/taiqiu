package com.apk.claw.android.v2.integration.network

import org.junit.Assert.assertEquals
import org.junit.Test

class V2BusinessApiConfigTest {

    @Test
    fun resolveBaseUrl_returnsOverride_whenOverrideIsNotBlank() {
        val config = V2BusinessApiConfig(
            defaultBaseUrl = "http://127.0.0.1:7000",
            overrideBaseUrlProvider = { " https://example.com/api " },
        )

        assertEquals("https://example.com/api/", config.resolveBaseUrl())
    }

    @Test
    fun resolveBaseUrl_returnsDefault_whenOverrideIsBlank() {
        val config = V2BusinessApiConfig(
            defaultBaseUrl = "http://127.0.0.1:7000",
            overrideBaseUrlProvider = { "   " },
        )

        assertEquals("http://127.0.0.1:7000/", config.resolveBaseUrl())
    }
}
