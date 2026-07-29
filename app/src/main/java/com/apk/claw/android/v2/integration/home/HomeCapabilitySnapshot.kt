package com.apk.claw.android.v2.integration.home

data class HomeCapabilitySnapshot(
    val accessibilityEnabled: Boolean,
    val notificationEnabled: Boolean,
    val overlayEnabled: Boolean,
    val batteryEnabled: Boolean,
    val storageEnabled: Boolean,
    val taskRunning: Boolean,
)
