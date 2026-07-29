package com.apk.claw.android.v2.integration.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2ApiEnvelopeTest {

    @Serializable
    private data class PayloadDto(
        @SerialName("access_token") val accessToken: String,
    )

    @Test
    fun defaultJson_decodesEnvelope_withPayload() {
        val payload = """
            {
              "code": 200,
              "message": "ok",
              "data": {
                "access_token": "token_123"
              },
              "timestamp": 1781578657805,
              "success": true
            }
        """.trimIndent()

        val envelope = V2Json.default.decodeFromString<V2ApiEnvelope<PayloadDto>>(payload)

        assertEquals(200, envelope.code)
        assertEquals("ok", envelope.message)
        assertEquals("token_123", envelope.data?.accessToken)
        assertEquals(1781578657805L, envelope.timestamp)
        assertTrue(envelope.success)
    }

    @Test
    fun isSuccessful_requiresSuccessFlag_andSuccessCode() {
        val successEnvelope = V2ApiEnvelope(
            code = 200,
            message = "ok",
            data = null,
            timestamp = 1L,
            success = true,
        )
        val failedEnvelope = successEnvelope.copy(success = false)
        val wrongCodeEnvelope = successEnvelope.copy(code = 400)

        assertTrue(successEnvelope.isSuccessful())
        assertFalse(failedEnvelope.isSuccessful())
        assertFalse(wrongCodeEnvelope.isSuccessful())
        assertNull(successEnvelope.data)
    }
}
