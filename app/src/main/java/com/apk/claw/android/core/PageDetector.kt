package com.apk.claw.android.core

import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 页面类型检测接口。
 */
interface PageDetector {
    /**
     * 检测当前页面类型。
     * @return 页面类型标识（字符串，由插件定义，如 "feed_video"）
     */
    fun detect(service: ClawAccessibilityService): String
    
    /**
     * 获取页面类型的友好显示名称。
     */
    fun getDisplayName(pageType: String): String
}
