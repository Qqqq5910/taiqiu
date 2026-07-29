package com.apk.claw.android.floating.floatingx

internal enum class FloatingXOverlayTapAction {
    SingleTap,
    DoubleTap,
}

internal class FloatingXOverlayTapPolicy(
    private val doubleTapTimeoutMs: Long,
) {
    private var lastClickUptimeMs: Long? = null

    fun onBubbleClick(uptimeMs: Long): FloatingXOverlayTapAction {
        val previousClickUptimeMs = lastClickUptimeMs
        if (previousClickUptimeMs != null && uptimeMs - previousClickUptimeMs <= doubleTapTimeoutMs) {
            lastClickUptimeMs = null
            return FloatingXOverlayTapAction.DoubleTap
        }

        lastClickUptimeMs = uptimeMs
        return FloatingXOverlayTapAction.SingleTap
    }
}
