package com.apk.claw.android.v2.integration.login

sealed class V2LoginApiFailure(message: String) : RuntimeException(message) {
    data object InvalidCode : V2LoginApiFailure("Invalid or expired SMS verification code.")
    data object RateLimitedMinute : V2LoginApiFailure("同一手机号1分钟内只能发送1条验证码，请稍后再试。")
    data object RateLimitedDaily : V2LoginApiFailure("同一手机号24小时内最多发送 10 条验证码。")
    data object RateLimitedIp : V2LoginApiFailure("当前 IP 地址每小时发送验证码次数已达上限（20 次），请稍后再试。")
    data object AccountDeactivated : V2LoginApiFailure("User account is deactivated. Please contact support.")
    data object ValidationFailed : V2LoginApiFailure("Request validation failed")
    data object InvalidRefreshToken : V2LoginApiFailure("Invalid refresh token.")
    data object SessionRevoked : V2LoginApiFailure("Session has been revoked.")
    data object RefreshExpired : V2LoginApiFailure("Refresh token has expired.")
    class Unknown(message: String) : V2LoginApiFailure(message)
}
