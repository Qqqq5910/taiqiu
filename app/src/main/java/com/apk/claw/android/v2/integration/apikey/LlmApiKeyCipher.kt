package com.apk.claw.android.v2.integration.apikey

import android.util.Base64
import com.apk.claw.android.v2.integration.network.V2Json
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString

object LlmApiKeyCipher {
    private const val SUPPORTED_ALGORITHM = "AES-256-GCM"
    private const val GCM_TAG_LENGTH_BITS = 128

    fun decrypt(encryptedApiKey: String, sharedSecret: String): String {
        if (sharedSecret.isBlank()) {
            throw ApiKeyDistributionFailure.ServerMisconfigured("LLM key encryption secret is not configured.")
        }

        return runCatching {
            val payloadJson = Base64.decode(encryptedApiKey, Base64.DEFAULT).toString(Charsets.UTF_8)
            val payload = V2Json.default.decodeFromString<EncryptedApiKeyPayload>(payloadJson)
            require(payload.alg == SUPPORTED_ALGORITHM) { "Unsupported encryption algorithm: ${payload.alg}" }

            val aesKey = MessageDigest.getInstance("SHA-256")
                .digest(sharedSecret.toByteArray(Charsets.UTF_8))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(aesKey, "AES"),
                GCMParameterSpec(GCM_TAG_LENGTH_BITS, Base64.decode(payload.nonce, Base64.DEFAULT)),
            )
            cipher.doFinal(Base64.decode(payload.ciphertext, Base64.DEFAULT)).toString(Charsets.UTF_8)
        }.getOrElse { error ->
            throw ApiKeyDistributionFailure.DecryptionFailed(error.message ?: "Failed to decrypt LLM API key")
        }
    }

    @Serializable
    private data class EncryptedApiKeyPayload(
        val v: Int,
        val alg: String,
        val nonce: String,
        @SerialName("ciphertext")
        val ciphertext: String,
    )
}
