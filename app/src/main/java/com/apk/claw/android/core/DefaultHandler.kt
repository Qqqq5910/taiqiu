package com.apk.claw.android.core

import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 兜底 Handler — 委托给 [UniversalPageHandler]。
 *
 * 保留此类仅为兼容现有引用（ClawAppManager 等），
 * 实际逻辑完全由 UniversalPageHandler 实现。
 */
object DefaultHandler : PageHandler {
    override fun extract(
        service: ClawAccessibilityService,
        pageType: String,
    ): Map<String, Any?> = UniversalPageHandler.extract(service, pageType)
}
