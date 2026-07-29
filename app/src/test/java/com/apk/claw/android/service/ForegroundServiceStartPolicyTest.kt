package com.apk.claw.android.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundServiceStartPolicyTest {

    @Test
    fun shouldAttemptStart_returnsFalse_forApplicationInitEvenWhenPermissionGranted() {
        val result = ForegroundServiceStartPolicy.shouldAttemptStart(
            trigger = ForegroundServiceStartTrigger.APPLICATION_INIT,
            hasNotificationPermission = true,
        )

        assertEquals(false, result)
    }

    @Test
    fun shouldAttemptStart_returnsFalse_forPostInitEvenWhenPermissionGranted() {
        val result = ForegroundServiceStartPolicy.shouldAttemptStart(
            trigger = ForegroundServiceStartTrigger.POST_INIT,
            hasNotificationPermission = true,
        )

        assertEquals(false, result)
    }

    @Test
    fun shouldAttemptStart_returnsTrue_forUserActionWhenPermissionGranted() {
        val result = ForegroundServiceStartPolicy.shouldAttemptStart(
            trigger = ForegroundServiceStartTrigger.USER_ACTION,
            hasNotificationPermission = true,
        )

        assertEquals(true, result)
    }

    @Test
    fun shouldAttemptStart_returnsFalse_whenPermissionMissing() {
        val result = ForegroundServiceStartPolicy.shouldAttemptStart(
            trigger = ForegroundServiceStartTrigger.USER_ACTION,
            hasNotificationPermission = false,
        )

        assertEquals(false, result)
    }
}
