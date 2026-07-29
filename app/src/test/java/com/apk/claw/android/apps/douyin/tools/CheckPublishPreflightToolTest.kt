package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.permission.PermissionPreflightChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckPublishPreflightToolTest {

    @Test
    fun toResultData_mapsEveryPermissionStatusAndAllowsPublishWhenOnlyNotificationMissing() {
        val status = PermissionPreflightChecker.Status(
            accessibilityOk = true,
            notificationOk = false,
            systemWindowOk = true,
            douyinOk = true,
            batteryOk = true,
            storageOk = true,
        )

        val data = CheckPublishPreflightTool.toResultData(status)

        assertEquals(true, data["accessibility_ok"])
        assertEquals(false, data["notification_ok"])
        assertEquals(true, data["system_window_ok"])
        assertEquals(true, data["douyin_ok"])
        assertEquals(true, data["battery_ok"])
        assertEquals(true, data["storage_ok"])
        assertEquals(false, data["all_ok"])
        assertEquals(true, data["publish_required_ok"])
        assertEquals("发布前置权限可用于发布，但通知栏常驻服务未运行", data["message"])
    }

    @Test
    fun toResultData_listsMissingRequiredPermissions() {
        val status = PermissionPreflightChecker.Status(
            accessibilityOk = false,
            notificationOk = true,
            systemWindowOk = false,
            douyinOk = true,
            batteryOk = false,
            storageOk = true,
        )

        val data = CheckPublishPreflightTool.toResultData(status)

        assertFalse(data["publish_required_ok"] as Boolean)
        assertFalse(data["all_ok"] as Boolean)
        val missing = data["missing_required"] as List<*>
        assertEquals(listOf("accessibility", "system_window", "battery"), missing)
        assertTrue((data["message"] as String).contains("无障碍服务"))
        assertTrue((data["message"] as String).contains("系统悬浮窗"))
        assertTrue((data["message"] as String).contains("电池优化白名单"))
    }
}
