package com.apk.claw.android.v2.integration.apikey

sealed class ApiKeyDistributionFailure(message: String) : RuntimeException(message) {
    class UserNotFound(message: String) : ApiKeyDistributionFailure(message)
    class AccountDeactivated(message: String) : ApiKeyDistributionFailure(message)
    class ServerMisconfigured(message: String) : ApiKeyDistributionFailure(message)
    class ValidationFailed(message: String) : ApiKeyDistributionFailure(message)
    class DecryptionFailed(message: String) : ApiKeyDistributionFailure(message)
    class Unknown(message: String) : ApiKeyDistributionFailure(message)
}
