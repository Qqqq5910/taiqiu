package com.apk.claw.android.v2.integration.home

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.apk.claw.android.appViewModel
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.service.ForegroundService

class DefaultHomeIntegration(
    private val context: Context,
) : HomeIntegration {

    override fun snapshot(): HomeCapabilitySnapshot {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return HomeCapabilitySnapshot(
            accessibilityEnabled = ClawAccessibilityService.isRunning(),
            notificationEnabled = ForegroundService.isRunning(),
            overlayEnabled = Settings.canDrawOverlays(context),
            batteryEnabled = powerManager.isIgnoringBatteryOptimizations(context.packageName),
            storageEnabled = isStoragePermissionGranted(),
            taskRunning = appViewModel.isTaskRunning(),
        )
    }

    private fun isStoragePermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }
}
