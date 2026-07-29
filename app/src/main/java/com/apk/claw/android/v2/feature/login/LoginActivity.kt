package com.apk.claw.android.v2.feature.login

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import com.apk.claw.android.appViewModel
import com.apk.claw.android.base.ComposeBaseActivity
import com.apk.claw.android.ui.home.HomeActivity
import com.apk.claw.android.v2.core.theme.SwarmClawTheme
import com.apk.claw.android.v2.integration.login.LoginIntegrationFactory
import com.blankj.utilcode.util.BarUtils

class LoginActivity : ComposeBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLoginStatusBarMode()
        val integration = LoginIntegrationFactory.create()
        setComposeContent {
            SwarmClawTheme(darkTheme = false) {
                LoginRoute(
                    loginIntegration = integration,
                    onLoginSuccess = {
                        appViewModel.updateAgentConfig()
                        startActivity(Intent(this, HomeActivity::class.java))
                        finish()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyLoginStatusBarMode()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLoginStatusBarMode()
    }

    private fun applyLoginStatusBarMode() {
        BarUtils.setStatusBarLightMode(this, true)
    }

    companion object {
        fun createIntent(context: Context): Intent {
            return Intent(context, LoginActivity::class.java)
        }
    }
}
