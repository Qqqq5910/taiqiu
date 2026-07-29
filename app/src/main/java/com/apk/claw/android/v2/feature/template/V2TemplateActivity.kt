package com.apk.claw.android.v2.feature.template

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.apk.claw.android.base.ComposeBaseActivity
import com.apk.claw.android.v2.core.theme.SwarmClawTheme

class V2TemplateActivity : ComposeBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent.getStringExtra(EXTRA_SOURCE).orEmpty().ifBlank { "launcher" }
        setComposeContent {
            SwarmClawTheme {
                V2TemplateRoute(
                    initialDestination = V2TemplateDestination(source = source),
                    navController = null,
                )
            }
        }
    }

    companion object {
        private const val EXTRA_SOURCE = "extra_source"

        fun createIntent(context: Context, source: String = "launcher"): Intent {
            return Intent(context, V2TemplateActivity::class.java)
                .putExtra(EXTRA_SOURCE, source)
        }
    }
}
