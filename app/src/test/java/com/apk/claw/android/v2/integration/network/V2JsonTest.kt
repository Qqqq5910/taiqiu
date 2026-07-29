package com.apk.claw.android.v2.integration.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Test

class V2JsonTest {

    @Serializable
    private enum class FixtureStatus {
        READY,
        UNKNOWN,
    }

    @Serializable
    private data class FixtureDto(
        @SerialName("task_name") val taskName: String,
        val status: FixtureStatus = FixtureStatus.UNKNOWN,
    )

    @Test
    fun defaultJson_ignoresUnknownKeys_and_mapsSerialName() {
        val payload = """
            {
              "task_name": "bootstrap",
              "ignored_field": "safe-to-ignore"
            }
        """.trimIndent()

        val dto = V2Json.default.decodeFromString<FixtureDto>(payload)

        assertEquals("bootstrap", dto.taskName)
        assertEquals(FixtureStatus.UNKNOWN, dto.status)
    }

    @Test
    fun defaultJson_coercesInvalidEnumValue_toDefault() {
        val payload = """
            {
              "task_name": "bootstrap",
              "status": "NOT_A_REAL_STATUS"
            }
        """.trimIndent()

        val dto = V2Json.default.decodeFromString<FixtureDto>(payload)

        assertEquals(FixtureStatus.UNKNOWN, dto.status)
    }
}
