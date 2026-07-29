package com.apk.claw.android.v2.integration.login

/**
 * 冷启动时先恢复/刷新登录态，再触发 MQTT 重连，避免通道先于凭证恢复而使用到陈旧配置。
 */
class LoginSessionStartupSync(
    private val restorer: SplashSessionRestorer,
    private val onMqttSessionReady: () -> Unit,
) {
    suspend fun restore(): SplashSessionRestoreResult {
        val result = restorer.restore()
        if (result.target == com.apk.claw.android.ui.splash.SplashRouteTarget.HOME && result.session != null) {
            onMqttSessionReady()
        }
        return result
    }
}
