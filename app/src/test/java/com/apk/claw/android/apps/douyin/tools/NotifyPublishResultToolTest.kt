package com.apk.claw.android.apps.douyin.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyPublishResultToolTest {

    @Test
    fun execute_successSuggestsPublishTaskSuccessOverlayParams() {
        val result = NotifyPublishResultTool().execute(
            mapOf("result" to "success", "message" to "已获取分享链接")
        )

        assertTrue(result.isSuccess)
        val data = result.data as Map<*, *>
        assertEquals(false, data["notified"])
        assertEquals("floating_overlay", data["next_tool"])
        val params = data["next_params"] as Map<*, *>
        assertEquals("show_panel", params["action"])
        assertEquals("publish_task", params["template"])
        assertEquals("publish_success", params["stage"])
        assertEquals("已获取分享链接", params["description"])
        assertEquals(8000L, params["auto_dismiss_ms"])
    }

    @Test
    fun execute_failureSuggestsPublishTaskFailedOverlayParamsWithoutAutoDismiss() {
        val result = NotifyPublishResultTool().execute(
            mapOf("result" to "failure", "message" to "未找到作品")
        )

        assertTrue(result.isSuccess)
        val data = result.data as Map<*, *>
        val params = data["next_params"] as Map<*, *>
        assertEquals("show_panel", params["action"])
        assertEquals("publish_task", params["template"])
        assertEquals("publish_failed", params["stage"])
        assertEquals("未找到作品", params["description"])
        assertFalse(params.containsKey("auto_dismiss_ms"))
    }
}
