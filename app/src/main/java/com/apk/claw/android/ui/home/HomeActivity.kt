package com.apk.claw.android.ui.home

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import com.apk.claw.android.R
import com.apk.claw.android.appViewModel
import com.apk.claw.android.base.BaseActivity
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.permission.PermissionPreflightChecker
import com.apk.claw.android.ui.guide.GuideActivity
import com.apk.claw.android.ui.settings.SettingsActivity
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.widget.CommonToolbar
import com.apk.claw.android.widget.KButton
import com.apk.claw.android.widget.PermissionCardView

/**
 * 首页 - 权限管理
 */
class HomeActivity : BaseActivity() {

    private lateinit var cardAccessibility: PermissionCardView
    private lateinit var cardSystemWindow: PermissionCardView
    private lateinit var cardDouyin: PermissionCardView
    private lateinit var cardBattery: PermissionCardView
    private lateinit var cardStorage: PermissionCardView
    private lateinit var btnCancelTask: KButton
    private lateinit var permissionReminderContainer: LinearLayout
    private var lastOverlayPermissionEnabled: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private val checkRunnable = object : Runnable {
        override fun run() {
            updateAllPermissionStatus()
            handler.postDelayed(this, 1000)
        }
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            Toast.makeText(this, R.string.home_storage_enabled, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.home_enable_storage, Toast.LENGTH_SHORT).show()
        }
        updateStorageStatus()
        updatePermissionReminderVisibility()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        initViews()
        showGuideIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        updateAllPermissionStatus()
        startStatusCheck()
        ChannelManager.ensureMqttConnectedIfEligible("home_resume")
    }

    override fun onPause() {
        super.onPause()
        stopStatusCheck()
    }

    private fun showGuideIfNeeded() {
        if (!KVUtils.isGuideShown()) {
            startActivity(Intent(this, GuideActivity::class.java))
        }
    }

    private fun initViews() {
        findViewById<CommonToolbar>(R.id.toolbar).apply {
            setTitleCentered(false)
            setTitle(getString(R.string.app_name))
            setActionIcon(R.drawable.ic_settings) {
                startActivity(Intent(this@HomeActivity, SettingsActivity::class.java))
            }
        }

        permissionReminderContainer = findViewById(R.id.permissionReminderContainer)
        cardSystemWindow = findViewById(R.id.cardSystemWindow)
        cardBattery = findViewById(R.id.cardBattery)
        cardDouyin = findViewById(R.id.cardDouyin)
        cardAccessibility = findViewById(R.id.cardAccessibility)
        cardStorage = findViewById(R.id.cardStorage)
        btnCancelTask = findViewById(R.id.btnCancelTask)

        btnCancelTask.setOnClickListener {
            if (appViewModel.isTaskRunning()) {
                appViewModel.cancelCurrentTask()
                Toast.makeText(this, R.string.home_cancel_task_success, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.home_no_task_running, Toast.LENGTH_SHORT).show()
            }
            updateCancelTaskVisibility()
        }

        cardSystemWindow.setOnClickListener { requestSystemWindowPermission() }
        cardBattery.setOnClickListener { requestBatteryPermission() }
        cardDouyin.setOnClickListener { requestDouyinPermissions() }
        cardAccessibility.setOnClickListener { requestAccessibilityPermission() }
        cardStorage.setOnClickListener { requestStoragePermission() }
    }

    private fun updateAllPermissionStatus() {
        updateSystemWindowStatus()
        updateBatteryStatus()
        updateDouyinStatus()
        updateAccessibilityStatus()
        updateStorageStatus()
        updatePermissionReminderVisibility()
        updateCancelTaskVisibility()
    }

    private fun updatePermissionReminderVisibility() {
        permissionReminderContainer.visibility = if (checkAllPermissionsGranted()) View.GONE else View.VISIBLE
    }

    private fun updateCancelTaskVisibility() {
        btnCancelTask.visibility = if (appViewModel.isTaskRunning()) View.VISIBLE else View.GONE
    }

    private fun updateAccessibilityStatus() {
        cardAccessibility.setPermissionEnabled(PermissionPreflightChecker.isAccessibilityEnabled())
    }

    private fun updateSystemWindowStatus() {
        val enabled = PermissionPreflightChecker.isSystemWindowEnabled(this)
        cardSystemWindow.setPermissionEnabled(enabled)
        lastOverlayPermissionEnabled = enabled
        if (enabled) {
            appViewModel.showFloatingOverlayBubbleIfPermitted()
        }
    }

    private fun updateDouyinStatus() {
        val status = PermissionPreflightChecker.getDouyinEnvironmentStatus(this)
        cardDouyin.setPermissionEnabled(status.allOk)
        cardDouyin.setSubItemViews(
            listOf(
                cardDouyin.createSubItemDescriptionView(
                    getString(R.string.home_douyin_check_version_numbered),
                ),
                cardDouyin.createSubItemDescriptionView(
                    getString(R.string.home_douyin_check_permissions_numbered),
                    addTopMargin = true,
                ),
                cardDouyin.createSubItemTextView(
                    text = getString(R.string.home_douyin_check_location),
                    enabled = status.locationOk,
                    addTopMargin = true,
                    startMarginDp = 20f,
                    onClick = ::openDouyinPermissionSettings,
                ),
                cardDouyin.createSubItemTextView(
                    text = getString(R.string.home_douyin_check_camera),
                    enabled = status.cameraOk,
                    startMarginDp = 20f,
                    onClick = ::openDouyinPermissionSettings,
                ),
                cardDouyin.createSubItemTextView(
                    text = getString(R.string.home_douyin_check_photos_videos),
                    enabled = status.photosAndVideosOk,
                    startMarginDp = 20f,
                    onClick = ::openDouyinPermissionSettings,
                ),
            )
        )
    }

    private fun updateBatteryStatus() {
        cardBattery.setPermissionEnabled(PermissionPreflightChecker.isBatteryOptimizationIgnored(this))
    }

    private fun updateStorageStatus() {
        cardStorage.setPermissionEnabled(PermissionPreflightChecker.isStoragePermissionGranted(this))
    }

    private fun checkAllPermissionsGranted(): Boolean {
        return PermissionPreflightChecker.isPublishRequirementsSatisfied(this)
    }

    private fun requestAccessibilityPermission() {
        if (!PermissionPreflightChecker.isAccessibilityEnabled()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, R.string.home_enable_accessibility, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, R.string.home_accessibility_enabled, Toast.LENGTH_SHORT).show()
        }
    }

    // private fun requestNotificationPermission() {
    //     // Android 13+ 需要申请通知权限
    //     if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    //         if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
    //                 != android.content.pm.PackageManager.PERMISSION_GRANTED) {
    //             // 使用 Activity Result API 请求权限
    //             notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    //             return
    //         }
    //     }

    //     startNotificationService()
    // }

    // private fun startNotificationService() {
    //     val started = ForegroundService.start(this, ForegroundServiceStartTrigger.USER_ACTION)
    //     if (started) {
    //         cardNotification.setPermissionEnabled(true)
    //         Toast.makeText(this, R.string.home_notification_enabled, Toast.LENGTH_SHORT).show()
    //     } else {
    //         Toast.makeText(this, R.string.home_need_notification_permission, Toast.LENGTH_SHORT).show()
    //         updateNotificationStatus()
    //     }
    // }

    private fun requestSystemWindowPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:$packageName".toUri()
            )
            startActivity(intent)
        } else {
            Toast.makeText(this, R.string.home_overlay_enabled, Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestDouyinPermissions() {
        if (PermissionPreflightChecker.isDouyinEnvironmentReady(this)) {
            Toast.makeText(this, R.string.home_douyin_ready, Toast.LENGTH_SHORT).show()
            return
        }
        openDouyinPermissionSettings()
        Toast.makeText(this, R.string.home_douyin_need_setup, Toast.LENGTH_LONG).show()
    }

    private fun openDouyinPermissionSettings() {
        openDouyinAppDetailsSettings()
    }

    private fun openDouyinAppDetailsSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${PermissionPreflightChecker.DOUYIN_PACKAGE_NAME}".toUri()
        }
        startActivity(intent)
    }

    private fun requestStoragePermission() {
        if (PermissionPreflightChecker.isStoragePermissionGranted(this)) {
            Toast.makeText(this, R.string.home_storage_enabled, Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = "package:$packageName".toUri()
            startActivity(intent)
            Toast.makeText(this, R.string.home_enable_storage, Toast.LENGTH_LONG).show()
        } else {
            storagePermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    private fun requestBatteryPermission() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            intent.data = "package:$packageName".toUri()
            startActivity(intent)
        } else {
            Toast.makeText(this, R.string.home_battery_ignored, Toast.LENGTH_SHORT).show()
        }
    }

    private fun startStatusCheck() {
        stopStatusCheck()
        handler.postDelayed(checkRunnable, 1000)
    }

    private fun stopStatusCheck() {
        handler.removeCallbacks(checkRunnable)
    }
}
