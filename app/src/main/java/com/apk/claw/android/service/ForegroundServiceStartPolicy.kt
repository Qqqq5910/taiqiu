package com.apk.claw.android.service

enum class ForegroundServiceStartTrigger {
    APPLICATION_INIT,
    POST_INIT,
    USER_ACTION,
    KEEP_ALIVE,
    BOOT_COMPLETED,
}

object ForegroundServiceStartPolicy {
    fun shouldAttemptStart(
        trigger: ForegroundServiceStartTrigger,
        hasNotificationPermission: Boolean,
    ): Boolean {
        if (!hasNotificationPermission) return false

        return when (trigger) {
            ForegroundServiceStartTrigger.APPLICATION_INIT,
            ForegroundServiceStartTrigger.POST_INIT,
            -> false

            ForegroundServiceStartTrigger.USER_ACTION,
            ForegroundServiceStartTrigger.KEEP_ALIVE,
            ForegroundServiceStartTrigger.BOOT_COMPLETED,
            -> true
        }
    }
}
