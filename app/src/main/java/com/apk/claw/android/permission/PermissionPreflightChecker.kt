package com.apk.claw.android.permission

import android.Manifest
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.service.ForegroundService

object PermissionPreflightChecker {
    const val DOUYIN_PACKAGE_NAME = "com.ss.android.ugc.aweme"
    private const val MIN_DOUYIN_VERSION_NAME = "37.0.0"

    data class Status(
        val accessibilityOk: Boolean,
        val notificationOk: Boolean,
        val systemWindowOk: Boolean,
        val douyinOk: Boolean,
        val batteryOk: Boolean,
        val storageOk: Boolean,
    ) {
        val allOk: Boolean
            get() = accessibilityOk &&
                notificationOk &&
                systemWindowOk &&
                douyinOk &&
                batteryOk &&
                storageOk

        val publishRequiredOk: Boolean
            get() = accessibilityOk &&
                systemWindowOk &&
                douyinOk &&
                batteryOk &&
                storageOk
    }

    fun check(context: Context): Status {
        return Status(
            accessibilityOk = isAccessibilityEnabled(),
            notificationOk = isPersistentNotificationEnabled(),
            systemWindowOk = isSystemWindowEnabled(context),
            douyinOk = isDouyinEnvironmentReady(context),
            batteryOk = isBatteryOptimizationIgnored(context),
            storageOk = isStoragePermissionGranted(context),
        )
    }

    fun isPublishRequirementsSatisfied(context: Context): Boolean {
        return check(context).publishRequiredOk
    }

    fun isAccessibilityEnabled(): Boolean {
        return ClawAccessibilityService.isRunning()
    }

    fun isPersistentNotificationEnabled(): Boolean {
        return ForegroundService.isRunning()
    }

    fun isSystemWindowEnabled(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isStoragePermissionGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    data class DouyinEnvironmentStatus(
        val versionOk: Boolean,
        val locationOk: Boolean,
        val cameraOk: Boolean,
        val photosAndVideosOk: Boolean,
    ) {
        val allOk: Boolean
            get() = versionOk && locationOk && cameraOk && photosAndVideosOk
    }

    fun getDouyinEnvironmentStatus(context: Context): DouyinEnvironmentStatus {
        val packageInfo = getDouyinPackageInfo(context)
        return DouyinEnvironmentStatus(
            versionOk = packageInfo?.let { isVersionAtLeast(it.versionName.orEmpty(), MIN_DOUYIN_VERSION_NAME) } ?: false,
            locationOk = packageInfo?.let { isDouyinLocationPermissionAllowed(it) } ?: false,
            cameraOk = packageInfo?.let { isDouyinCameraPermissionAllowed(it) } ?: false,
            photosAndVideosOk = packageInfo?.let { isDouyinPhotosAndVideosPermissionAllowed(it) } ?: false,
        )
    }

    fun isDouyinEnvironmentReady(context: Context): Boolean {
        return getDouyinEnvironmentStatus(context).allOk
    }

    private fun getDouyinPackageInfo(context: Context): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    DOUYIN_PACKAGE_NAME,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(DOUYIN_PACKAGE_NAME, PackageManager.GET_PERMISSIONS)
            }
        }.getOrNull()
    }

    private fun isDouyinLocationPermissionAllowed(packageInfo: PackageInfo): Boolean {
        return hasAnyPermissionGranted(
            packageInfo,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
        )
    }

    private fun isDouyinCameraPermissionAllowed(packageInfo: PackageInfo): Boolean {
        return isPermissionGranted(packageInfo, Manifest.permission.CAMERA)
    }

    private fun isDouyinPhotosAndVideosPermissionAllowed(packageInfo: PackageInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isPermissionGranted(packageInfo, "android.permission.READ_MEDIA_IMAGES") &&
                isPermissionGranted(packageInfo, "android.permission.READ_MEDIA_VIDEO")
        } else {
            hasAnyPermissionGranted(packageInfo, douyinPhotosAndVideosPermissions())
        }
    }

    private fun hasAnyPermissionGranted(packageInfo: PackageInfo, permissions: Array<String>): Boolean {
        return permissions.any { permission -> isPermissionGranted(packageInfo, permission) }
    }

    private fun isPermissionGranted(packageInfo: PackageInfo, permission: String): Boolean {
        val requestedPermissions = packageInfo.requestedPermissions ?: return false
        val index = requestedPermissions.indexOf(permission)
        if (index < 0) return false
        val flags = packageInfo.requestedPermissionsFlags?.getOrNull(index) ?: return false
        return flags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
    }

    private fun douyinPhotosAndVideosPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO",
            )
        } else {
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        }
    }

    private fun isVersionAtLeast(current: String, minimum: String): Boolean {
        val currentParts = current.toVersionParts()
        val minimumParts = minimum.toVersionParts()
        val maxSize = maxOf(currentParts.size, minimumParts.size)
        for (index in 0 until maxSize) {
            val currentPart = currentParts.getOrElse(index) { 0 }
            val minimumPart = minimumParts.getOrElse(index) { 0 }
            if (currentPart != minimumPart) return currentPart > minimumPart
        }
        return true
    }

    private fun String.toVersionParts(): List<Int> {
        return split('.', '-', '_').map { part ->
            part.takeWhile(Char::isDigit).toIntOrNull() ?: 0
        }
    }
}
