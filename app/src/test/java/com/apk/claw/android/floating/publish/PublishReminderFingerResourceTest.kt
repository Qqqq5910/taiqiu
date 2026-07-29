package com.apk.claw.android.floating.publish

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class PublishReminderFingerResourceTest {

    @Test
    fun publishReminderFingerResource_isWebpAnimationSource() {
        val file = File("src/main/res/drawable/publish_reminder_finger.webp")
        val header = file.inputStream().use { stream ->
            ByteArray(WEBP_HEADER_LENGTH).also { bytes ->
                val bytesRead = stream.read(bytes)
                require(bytesRead == WEBP_HEADER_LENGTH) { "publish_reminder_finger.webp is too small" }
            }
        }

        assertEquals("RIFF", header.decodeAscii(startIndex = 0, endIndex = 4))
        assertEquals("WEBP", header.decodeAscii(startIndex = 8, endIndex = 12))
    }

    private companion object {
        const val WEBP_HEADER_LENGTH = 12

        fun ByteArray.decodeAscii(startIndex: Int, endIndex: Int): String {
            return copyOfRange(startIndex, endIndex).toString(Charsets.US_ASCII)
        }
    }
}
