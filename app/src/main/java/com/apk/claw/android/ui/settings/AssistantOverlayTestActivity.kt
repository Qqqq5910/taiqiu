package com.apk.claw.android.ui.settings

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.apk.claw.android.R
import com.apk.claw.android.base.BaseActivity
import com.apk.claw.android.floating.FloatingOverlayInternalExecutor
import com.apk.claw.android.floating.publish.PublishTaskOverlayTestCatalog
import com.apk.claw.android.widget.CommonToolbar
import com.apk.claw.android.widget.MenuGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AssistantOverlayTestActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_assistant_overlay_test)

        initToolbar()
        initStateList()
    }

    private fun initToolbar() {
        findViewById<CommonToolbar>(R.id.toolbar).apply {
            setTitle(getString(R.string.assistant_overlay_test_title))
            showBackButton(true) { finish() }
        }
    }

    private fun initStateList() {
        val stateGroup = findViewById<MenuGroup>(R.id.stateGroup)
        val items = PublishTaskOverlayTestCatalog.items()
        stateGroup.setTitle(getString(R.string.assistant_overlay_test_group_states))
        items.forEachIndexed { index, item ->
            stateGroup.addMenuItem(
                leadingIcon = R.drawable.ic_window,
                title = item.title,
                onClick = {
                    if (item.id == "download_failed") {
                        executeDownloadFailedRetryDemo(item.id, item.params)
                    } else {
                        executeOverlayTool(item.id, item.params)
                    }
                },
                showDivider = index != items.lastIndex,
            )
        }
    }

    private fun executeOverlayTool(itemId: String, params: Map<String, Any>) {
        if (!ensureOverlayPermission()) return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                FloatingOverlayInternalExecutor.execute(testOverlayParams(itemId, params))
            }
            val text = if (result.isSuccess) result.data.toString() else result.error.orEmpty()
            Toast.makeText(this@AssistantOverlayTestActivity, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun executeDownloadFailedRetryDemo(itemId: String, params: Map<String, Any>) {
        if (!ensureOverlayPermission()) return
        lifecycleScope.launch {
            val overlayId = testOverlayId(itemId)
            val failedResult = withContext(Dispatchers.IO) {
                FloatingOverlayInternalExecutor.execute(
                    testOverlayParams(itemId, params) + mapOf(
                        "timeout_ms" to 60_000,
                    ),
                )
            }
            val retryRequested = (failedResult.data as? Map<*, *>)?.get("result") == "retry_download"
            if (!failedResult.isSuccess || !retryRequested) {
                val text = if (failedResult.isSuccess) failedResult.data.toString() else failedResult.error.orEmpty()
                Toast.makeText(this@AssistantOverlayTestActivity, text, Toast.LENGTH_SHORT).show()
                return@launch
            }
            playDownloadProgressDemo(overlayId, params)
        }
    }

    private suspend fun playDownloadProgressDemo(
        overlayId: String,
        baseParams: Map<String, Any>,
    ) {
        for (progressPercent in 0..100 step 10) {
            val progress = progressPercent / 100f
            val progressParams = buildMap<String, Any> {
                putAll(baseParams)
                put("overlay_id", overlayId)
                put("action", "show_panel")
                put("stage", "downloading_material")
                put("download_failed", false)
                put("download_progress", progress)
                put("download_progress_text", "素材打包下载中($progressPercent%)")
                if (progressPercent == 100) {
                    put("auto_dismiss_ms", 600L)
                }
            }
            withContext(Dispatchers.IO) {
                FloatingOverlayInternalExecutor.execute(progressParams)
            }
            if (progressPercent < 100) delay(220L)
        }
    }

    private fun ensureOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        Toast.makeText(this, R.string.home_need_overlay_for_bubble_test, Toast.LENGTH_SHORT).show()
        requestSystemWindowPermission()
        return false
    }

    private fun requestSystemWindowPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                "package:$packageName".toUri(),
            )
            startActivity(intent)
        } else {
            Toast.makeText(this, R.string.home_overlay_enabled, Toast.LENGTH_SHORT).show()
        }
    }

    private fun testOverlayParams(itemId: String, params: Map<String, Any>): Map<String, Any> {
        return params + mapOf(
            "overlay_id" to testOverlayId(itemId),
        )
    }

    private fun testOverlayId(itemId: String): String = "test_$itemId"
}
