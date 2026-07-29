package com.apk.claw.android

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.apk.claw.android.core.UniversalPageHandler
import com.apk.claw.android.service.ClawAccessibilityService
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun dumpUi() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val uiAutomation = instrumentation.uiAutomation
        
        // Wait up to 10 seconds for a non-null root window
        var root: AccessibilityNodeInfo? = null
        for (i in 0 until 20) {
            root = uiAutomation.rootInActiveWindow
            if (root != null && root.childCount > 0) {
                break
            }
            Thread.sleep(500)
        }
        
        if (root == null) {
            Log.e("DUMP_UI_LAYOUT", "ERROR: root is null")
            return
        }

        val dummyService = object : ClawAccessibilityService() {
            override fun getScreenWidth(): Int = 1080
            override fun getScreenHeight(): Int = 2400
            override fun getScreenRect(r: AccessibilityNodeInfo?): Rect {
                return Rect(0, 0, 1080, 2400)
            }
            override fun getScreenSummary(): String {
                return "Mock Screen Summary for test"
            }
            override fun getRootWithPrefetch(): AccessibilityNodeInfo? {
                return uiAutomation.rootInActiveWindow
            }
        }
        
        Log.i("DUMP_UI_LAYOUT", "Invoking UniversalPageHandler.extract...")
        val map = UniversalPageHandler.extract(dummyService, "unknown")
        
        Log.i("DUMP_UI_LAYOUT", "--- START DUMP ---")
        val jsonString = org.json.JSONObject(map).toString(2)
        val lines = jsonString.split("\n")
        for (line in lines) {
            Log.i("DUMP_UI_LAYOUT", line)
        }
        Log.i("DUMP_UI_LAYOUT", "--- END DUMP ---")
    }
}
