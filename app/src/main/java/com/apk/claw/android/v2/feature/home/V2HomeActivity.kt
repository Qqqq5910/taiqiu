package com.apk.claw.android.v2.feature.home

import android.os.Bundle
import com.apk.claw.android.base.ComposeBaseActivity
import com.apk.claw.android.v2.core.theme.SwarmClawTheme
import com.apk.claw.android.v2.integration.home.DefaultHomeIntegration

class V2HomeActivity : ComposeBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val homeIntegration = DefaultHomeIntegration(this)
        setComposeContent {
            SwarmClawTheme {
                V2HomeRoute(
                    homeIntegration = homeIntegration,
                    onBackClick = { finish() },
                )
            }
        }
    }
}
