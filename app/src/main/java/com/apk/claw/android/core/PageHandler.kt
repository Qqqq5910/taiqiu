package com.apk.claw.android.core

import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 页面语义提取接口。
 */
interface PageHandler {
    /**
     * 提取当前页面的语义状态。
     * @param service 无障碍服务实例
     * @param pageType 页面类型标识（字符串，由插件定义）
     */
    fun extract(
        service: ClawAccessibilityService,
        pageType: String,
    ): Map<String, Any?>
}
