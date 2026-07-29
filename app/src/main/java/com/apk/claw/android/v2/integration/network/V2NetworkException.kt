package com.apk.claw.android.v2.integration.network

sealed class V2NetworkException(message: String) : RuntimeException(message) {
    class HttpFailure(
        val statusCode: Int,
        message: String,
    ) : V2NetworkException(message)

    class ApiFailure(
        val code: Int,
        message: String,
    ) : V2NetworkException(message)

    class Unauthorized(message: String) : V2NetworkException(message)

    class SerializationFailure(message: String, cause: Throwable) : V2NetworkException(message) {
        init {
            initCause(cause)
        }
    }
}
