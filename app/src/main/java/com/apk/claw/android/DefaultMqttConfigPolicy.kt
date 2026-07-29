package com.apk.claw.android

object DefaultMqttConfigPolicy {
    fun shouldApplyDefaultCredentials(
        manualConfigured: Boolean,
        loginMqttUsername: String,
        loginMqttPassword: String,
    ): Boolean {
        if (manualConfigured) return false
        return loginMqttUsername.isBlank() || loginMqttPassword.isBlank()
    }
}
