package com.apk.claw.android.v2.integration.network

import okhttp3.Interceptor
import okhttp3.RequestBody
import okio.Buffer
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import kotlin.math.max

class BusinessApiDebugInterceptor(
    private val logger: (String) -> Unit = { _ -> },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val requestBody = request.body?.readBodyAsString().orEmpty()
        logger("--> ${request.method} ${request.url}")
        if (request.headers.size > 0) {
            logger("request_headers=${request.headers}")
        }
        if (requestBody.isNotBlank()) {
            logger("request_body=$requestBody")
        }
        logger("curl=${request.toCurl(requestBody)}")

        val startNs = System.nanoTime()
        return try {
            val response = chain.proceed(request)
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
            val responseBody = response.peekBody(MAX_LOG_BYTES)
            logger("<-- ${response.code} ${response.message} ${request.url} (${elapsedMs}ms)")
            if (response.headers.size > 0) {
                logger("response_headers=${response.headers}")
            }
            val responseText = responseBody.string()
            if (responseText.isNotBlank()) {
                logger("response_body=$responseText")
            }
            response
        } catch (error: IOException) {
            logger("<-- HTTP FAILED: ${error::class.java.simpleName}: ${error.message} ${request.url}")
            throw error
        }
    }

    private fun RequestBody.readBodyAsString(): String {
        val buffer = Buffer()
        writeTo(buffer)
        val charset = contentType()?.charset(StandardCharsets.UTF_8) ?: StandardCharsets.UTF_8
        return buffer.readString(charset)
    }

    private fun okhttp3.Request.toCurl(requestBody: String): String {
        val parts = mutableListOf("curl", "-X", method.quoted())
        headers.forEach { header ->
            parts += "-H"
            parts += "${header.first}: ${header.second}".quoted()
        }
        if (requestBody.isNotBlank()) {
            parts += "--data"
            parts += requestBody.quoted()
        }
        parts += url.toString().quoted()
        return parts.joinToString(" ")
    }

    private fun String.quoted(): String {
        return "'" + replace("'", "'\\''") + "'"
    }

    companion object {
        private const val TAG = "BizApiDebug"
        private const val MAX_LOG_BYTES = 1024L * 1024L
    }
}
