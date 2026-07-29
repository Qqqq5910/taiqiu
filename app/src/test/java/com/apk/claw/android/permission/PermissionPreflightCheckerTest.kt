package com.apk.claw.android.permission

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionPreflightCheckerTest {

    @Test
    fun publishRequiredOk_returnsTrue_whenOnlyNotificationIsMissing() {
        val status = PermissionPreflightChecker.Status(
            accessibilityOk = true,
            notificationOk = false,
            systemWindowOk = true,
            douyinOk = true,
            batteryOk = true,
            storageOk = true,
        )

        assertEquals(true, status.publishRequiredOk)
    }

    @Test
    fun publishRequiredOk_returnsFalse_whenAnyRequiredPermissionIsMissing() {
        val status = PermissionPreflightChecker.Status(
            accessibilityOk = true,
            notificationOk = true,
            systemWindowOk = false,
            douyinOk = true,
            batteryOk = true,
            storageOk = true,
        )

        assertEquals(false, status.publishRequiredOk)
    }
}
