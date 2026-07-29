package com.apk.claw.android.tool.impl

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.utils.XLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AskUserTool : BaseTool() {

    companion object {
        private const val TAG = "AskUserTool"
    }

    override fun getName() = "ask_user"
    override fun getDisplayName() = "请求用户协助"

    override fun getDescriptionEN() =
        "Send a message to the user and block until they respond. A system dialog will show your message with two buttons: 'Resolved, Continue' and 'Cancel Task'. Use this ONLY when: (1) Auto-recovery for a popup failed and you need the user to manually close it. (2) You encounter a situation requiring subjective user judgment. Do NOT use this for normal progress notifications. Returns success with result='continue' or result='cancel'."

    override fun getDescriptionCN() =
        "向用户发送一条消息并阻塞等待响应。系统会弹出对话框显示你的消息和两个按钮：'已处理，继续' 和 '取消任务'。仅在以下场景使用：(1) 自动修复弹窗失败后，请求用户手动关闭它；(2) 遇到需要用户主观判断的异常情况。禁止用于普通进度通知。返回 success 且 result 为 'continue' 或 'cancel'。"

    override fun getParameters() = listOf(
        ToolParameter("message", "string", "告诉用户当前情况和需要做什么（简明扼要）", true)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val message = requireString(params, "message")
        
        val service = ClawAccessibilityService.getInstance()
        if (service == null) {
            return ToolResult.error("无障碍服务未运行，无法弹出对话框")
        }


        val resultRef = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)

        Handler(Looper.getMainLooper()).post {
            try {
                val dialog = AlertDialog.Builder(service)
                    .setTitle("🤖 助手需要你的帮助")
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton("已处理，继续") { _, _ ->
                        resultRef.set("continue")
                        latch.countDown()
                    }
                    .setNegativeButton("取消任务") { _, _ ->
                        resultRef.set("cancel")
                        latch.countDown()
                    }
                    .create()

                // 必须设置为系统弹窗类型才能在服务中显示
                dialog.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                dialog.show()
            } catch (e: Exception) {
                XLog.e(TAG, "Failed to show AlertDialog", e)
                resultRef.set("error: \${e.message}")
                latch.countDown()
            }
        }

        // 阻塞等待用户点击（最多等 5 分钟）
        val awaited = latch.await(5, TimeUnit.MINUTES)
        
        if (!awaited) {
            XLog.w(TAG, "AskUserTool timed out waiting for user response")
            return ToolResult.error("等待用户响应超时")
        }

        val res = resultRef.get()
        if (res != null && res.startsWith("error:")) {
            return ToolResult.error("弹窗展示失败: \$res")
        }

        return ToolResult.success(mapOf("result" to res))
    }
}
