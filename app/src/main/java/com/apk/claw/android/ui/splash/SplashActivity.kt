package com.apk.claw.android.ui.splash

import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.apk.claw.android.R
import com.apk.claw.android.appViewModel
import com.apk.claw.android.base.BaseActivity
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.ui.home.HomeActivity
import com.apk.claw.android.v2.feature.login.LoginActivity
import com.apk.claw.android.v2.integration.apikey.LlmApiKeySync
import com.apk.claw.android.v2.integration.login.KvLoginSessionStore
import com.apk.claw.android.v2.integration.login.LoginIntegrationFactory
import com.apk.claw.android.v2.integration.login.LoginSessionStartupSync
import com.apk.claw.android.v2.integration.login.LoginSessionValidator
import com.apk.claw.android.v2.integration.login.SplashSessionRestorer
import kotlinx.coroutines.launch

/**
 * 启动页 - 始终进入首页，未配置 LLM 也可进入，可在设置中配置
 */
class SplashActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { /* 启动页不允许返回 */ }
        })

        val integration = LoginIntegrationFactory.create()
        val restorer = SplashSessionRestorer(
            sessionStore = KvLoginSessionStore(),
            sessionValidator = LoginSessionValidator(),
            refreshSession = { session -> integration.refreshSession(session) },
        )
        val startupSync = LoginSessionStartupSync(
            restorer = restorer,
            onMqttSessionReady = { ChannelManager.ensureMqttConnectedIfEligible("splash_session_ready") },
        )

        lifecycleScope.launch {
            val restoreResult = startupSync.restore()
            if (restoreResult.target == SplashRouteTarget.HOME && restoreResult.session != null) {
                if (LlmApiKeySync.syncForPhone(restoreResult.session.phone)) {
                    appViewModel.updateAgentConfig()
                }
            }
            val routeTarget = SplashRouteResolver.resolve(restoreResult.target)
            val targetIntent = when (routeTarget) {
                SplashRouteTarget.LOGIN -> LoginActivity.createIntent(this@SplashActivity)
                SplashRouteTarget.HOME -> Intent(this@SplashActivity, HomeActivity::class.java)
            }
            targetIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            startActivity(targetIntent)
            finish()
        }
    }
}
