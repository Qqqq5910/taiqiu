package com.apk.claw.android.apps.douyin.tools

import com.apk.claw.android.ClawApplication
import com.apk.claw.android.permission.PermissionPreflightChecker
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

class CheckPublishPreflightTool : BaseTool() {

    override fun getName() = "dy_check_publish_preflight"
    override fun getDisplayName() = "抖音-发布前置权限检查"

    override fun getDescriptionEN() = "Check whether the current device has the permissions required before a Douyin publish flow. Returns status fields only and does not display UI."

    override fun getDescriptionCN() =
        "检查抖音发布流程开始前所需权限，只返回权限状态字段，不展示 UI。返回字段包括 accessibility_ok、notification_ok、system_window_ok、douyin_ok、battery_ok、storage_ok、all_ok、publish_required_ok、missing_required、message。"

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        return runCatching {
            ToolResult.success(toResultData(PermissionPreflightChecker.check(ClawApplication.instance)))
        }.getOrElse { error ->
            ToolResult.error("发布前置权限检查失败: ${error.message ?: error::class.java.simpleName}")
        }
    }

    companion object {
        fun toResultData(status: PermissionPreflightChecker.Status): Map<String, Any> {
            val missingRequired = buildList {
                if (!status.accessibilityOk) add("accessibility")
                if (!status.systemWindowOk) add("system_window")
                if (!status.douyinOk) add("douyin")
                if (!status.batteryOk) add("battery")
                if (!status.storageOk) add("storage")
            }
            return mapOf(
                "accessibility_ok" to status.accessibilityOk,
                "notification_ok" to status.notificationOk,
                "system_window_ok" to status.systemWindowOk,
                "douyin_ok" to status.douyinOk,
                "battery_ok" to status.batteryOk,
                "storage_ok" to status.storageOk,
                "all_ok" to status.allOk,
                "publish_required_ok" to status.publishRequiredOk,
                "missing_required" to missingRequired,
                "message" to messageFor(status, missingRequired),
            )
        }

        private fun messageFor(
            status: PermissionPreflightChecker.Status,
            missingRequired: List<String>,
        ): String {
            if (status.allOk) return "发布前置权限已通过"
            if (status.publishRequiredOk && !status.notificationOk) {
                return "发布前置权限可用于发布，但通知栏常驻服务未运行"
            }
            val missingLabels = missingRequired.map { key ->
                when (key) {
                    "accessibility" -> "无障碍服务"
                    "system_window" -> "系统悬浮窗"
                    "douyin" -> "抖音环境"
                    "battery" -> "电池优化白名单"
                    "storage" -> "存储权限"
                    else -> key
                }
            }
            return "发布前置权限未通过：${missingLabels.joinToString("、")}"
        }
    }
}
