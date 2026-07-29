package com.apk.claw.android.floating

import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.apk.claw.android.ClawApplication
import com.apk.claw.android.floating.floatingx.FloatingOverlayBridge
import com.apk.claw.android.floating.floatingx.FloatingXOverlayManager
import com.apk.claw.android.floating.model.FloatingOverlayUiState
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.FloatingOverlayToolContract
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

object FloatingOverlayInternalExecutor {

    fun execute(params: Map<String, Any>): ToolResult {
        return try {
            when (val action = FloatingOverlayToolContract.parseAction(params)) {
                FloatingOverlayToolContract.ACTION_DISMISS -> dismissOverlay()
                FloatingOverlayToolContract.ACTION_RESET_IDLE -> resetIdleOverlay()
                FloatingOverlayToolContract.ACTION_SHOW_BUBBLE,
                FloatingOverlayToolContract.ACTION_SHOW_PANEL,
                FloatingOverlayToolContract.ACTION_REQUEST_CHOICE -> executeShowAction(action, params)
                else -> ToolResult.error("不支持的 floating_overlay action: $action")
            }
        } catch (e: IllegalArgumentException) {
            ToolResult.error(e.message ?: "floating_overlay 参数错误")
        } catch (e: Exception) {
            ToolResult.error("floating_overlay 执行失败: ${e.message}")
        }
    }

    private fun executeShowAction(action: String, params: Map<String, Any>): ToolResult {
        val app = ClawApplication.instance
        if (!Settings.canDrawOverlays(app)) {
            return ToolResult.error("系统悬浮窗权限未开启")
        }
        val overlayId = params["overlay_id"]?.toString()?.takeIf { it.isNotBlank() }
            ?: "overlay_${System.currentTimeMillis()}"
        val state = FloatingOverlayToolContract.parseState(params, overlayId)
        if (action == FloatingOverlayToolContract.ACTION_REQUEST_CHOICE) {
            return requestChoice(state)
        }
        val error = runOnMainSync {
            FloatingXOverlayManager.show(app, state)
            null
        }
        error?.let { return ToolResult.error(it) }
        return ToolResult.success(
            mapOf(
                "overlay_id" to overlayId,
                "status" to "shown",
            ),
        )
    }

    private fun requestChoice(state: FloatingOverlayUiState): ToolResult {
        val app = ClawApplication.instance
        runBlocking {
            FloatingOverlayBridge.register(state.overlayId)
        }
        val showError = runOnMainSync {
            FloatingXOverlayManager.show(app, state)
            null
        }
        showError?.let { return ToolResult.error(it) }

        val result = runBlocking {
            FloatingOverlayBridge.awaitResult(state.overlayId, state.timeoutMs)
        }
        if (result.source == "timeout") {
            runOnMainSync {
                FloatingXOverlayManager.update(state.copy(panelVisible = false))
                null
            }
        }
        return ToolResult.success(result.toMap())
    }

    private fun dismissOverlay(): ToolResult {
        val error = runOnMainSync {
            FloatingXOverlayManager.hidePanel()
            null
        }
        error?.let { return ToolResult.error(it) }
        return ToolResult.success(
            mapOf(
                "status" to "dismissed",
                "target" to "panel",
                "bubble_visible" to true,
            ),
        )
    }

    private fun resetIdleOverlay(): ToolResult {
        val error = runOnMainSync {
            FloatingXOverlayManager.resetToIdle()
            null
        }
        error?.let { return ToolResult.error(it) }
        return ToolResult.success(
            mapOf(
                "status" to "idle",
                "target" to "bubble",
                "bubble_visible" to true,
            ),
        )
    }

    private fun runOnMainSync(block: () -> String?): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { block() }.getOrElse { it.message ?: "主线程执行失败" }
        }
        val result = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            result.set(runCatching { block() }.getOrElse { it.message ?: "主线程执行失败" })
            latch.countDown()
        }
        latch.await()
        return result.get()
    }
}
