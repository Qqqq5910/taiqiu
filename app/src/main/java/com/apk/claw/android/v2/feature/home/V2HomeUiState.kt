package com.apk.claw.android.v2.feature.home

data class V2HomeUiState(
    val accessibilityEnabled: Boolean = false,
    val notificationEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val batteryEnabled: Boolean = false,
    val storageEnabled: Boolean = false,
    val taskRunning: Boolean = false,
)
