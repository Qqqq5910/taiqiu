package com.apk.claw.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultMqttConfigPolicyTest {

    @Test
    fun shouldApplyDefaultCredentials_returnsFalse_whenUserManuallyConfiguredMqtt() {
        assertFalse(
            DefaultMqttConfigPolicy.shouldApplyDefaultCredentials(
                manualConfigured = true,
                loginMqttUsername = "",
                loginMqttPassword = "",
            )
        )
    }

    @Test
    fun shouldApplyDefaultCredentials_returnsFalse_whenLoginMqttCredentialsExist() {
        assertFalse(
            DefaultMqttConfigPolicy.shouldApplyDefaultCredentials(
                manualConfigured = false,
                loginMqttUsername = "user_15026612677",
                loginMqttPassword = "access_15026612677",
            )
        )
    }

    @Test
    fun shouldApplyDefaultCredentials_returnsTrue_whenNoManualConfigAndNoLoginMqttCredentials() {
        assertTrue(
            DefaultMqttConfigPolicy.shouldApplyDefaultCredentials(
                manualConfigured = false,
                loginMqttUsername = "",
                loginMqttPassword = "",
            )
        )
    }

    @Test
    fun shouldApplyDefaultCredentials_returnsTrue_whenLoginMqttCredentialsAreIncomplete() {
        assertTrue(
            DefaultMqttConfigPolicy.shouldApplyDefaultCredentials(
                manualConfigured = false,
                loginMqttUsername = "user_15026612677",
                loginMqttPassword = "",
            )
        )
    }
}
