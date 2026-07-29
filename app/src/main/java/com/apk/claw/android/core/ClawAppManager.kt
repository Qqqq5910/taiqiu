package com.apk.claw.android.core

import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinPlugin
import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 应用插件管理器。
 * 负责维护所有已注册的 App 插件，并根据当前活跃窗口识别正在运行的 App。
 */
object ClawAppManager {
    private const val TAG = "ClawAppManager"

    private val plugins = mutableMapOf<String, AppPlugin>()
    private val encounteredApps = mutableSetOf<String>()

    init {
        // 注册已有的插件
        registerPlugin(DouyinPlugin)
    }

    fun registerPlugin(plugin: AppPlugin) {
        plugins[plugin.appId] = plugin
        Log.d(TAG, "Registered plugin: ${plugin.appName} (${plugin.appId})")
    }

    fun getPlugin(appId: String): AppPlugin? = plugins[appId]

    /**
     * 检测当前活跃的 App 插件。
     */
    fun detectActivePlugin(service: ClawAccessibilityService): AppPlugin? {
        // 1. 优先通过 windows 列表寻找最顶层的应用程序窗口包名，避免键盘弹出或悬浮窗遮挡时被误识别为 unknown
        try {
            val windows = service.windows
            if (!windows.isNullOrEmpty()) {
                for (window in windows) {
                    if (window?.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) {
                        val root = window.root
                        if (root != null) {
                            val appId = root.packageName?.toString()
                            root.recycle() // 回收节点以防泄漏
                            if (appId != null && plugins.containsKey(appId)) {
                                val plugin = plugins[appId]
                                if (plugin != null) {
                                    if (encounteredApps.add(appId)) {
                                        Log.i(TAG, "Encountered new app via windows: ${plugin.appName} ($appId)")
                                    }
                                    return plugin
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "detectActivePlugin via windows failed: ${e.message}")
        }

        // 2. 兜底逻辑：通过 rootInActiveWindow
        val rootNode = service.rootInActiveWindow ?: return null
        val appId = rootNode.packageName?.toString() ?: return null
        
        val plugin = plugins[appId]
        if (plugin != null) {
            if (encounteredApps.add(appId)) {
                Log.i(TAG, "Encountered new app: ${plugin.appName} ($appId)")
            }
        }
        return plugin
    }

    /**
     * 获取所有已注册的 App 插件（含未 encounter 的，供 Debug 用）。
     */
    fun getRegisteredPlugins(): List<AppPlugin> = plugins.values.toList()

    /**
     * 获取所有已遇到过的 App 插件。
     */
    fun getEncounteredPlugins(): List<AppPlugin> {
        return encounteredApps.mapNotNull { plugins[it] }
    }

    fun getSnapshot(service: ClawAccessibilityService): String {
        val plugin = detectActivePlugin(service)
        val keyboardVisible = isKeyboardVisible(service)
        val snapshotMap = buildMap<String, Any?> {
            if (plugin != null) {
                val pageType = plugin.getPageDetector().detect(service)
                val ctxMap = mutableMapOf<String, Any>("app" to plugin.appName)
                if (pageType != "unknown") {
                    ctxMap["page"] = pageType
                }
                put("ctx", ctxMap)

                try {
                    val map = UniversalPageHandler.extract(service, pageType)
                    putAll(map)
                } catch (e: Exception) {
                    Log.w(TAG, "extract failed: ${e.message}")
                    put("error", e.message ?: "unknown error")
                }
            } else {
                // app 未注册插件，首先尝试通过 UniversalPageHandler 提取包含节点坐标的完整状态，使大模型可以定位并点击按钮
                put("ctx", mapOf("app" to "unknown"))
                var extracted = false
                try {
                    val map = UniversalPageHandler.extract(service, "unknown")
                    val nodes = map["nodes"] as? List<*>
                    if (!nodes.isNullOrEmpty()) {
                        putAll(map)
                        extracted = true
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "UniversalPageHandler extract failed for unknown app: ${e.message}")
                }

                if (!extracted) {
                    // 无障碍提取不到节点 → 直接 OCR 降级（跳过纯文本中间层，因为没有坐标对大模型无用）
                    val ocrSnapshot = ScreenOcrFallback.buildOcrSnapshot(service)
                    if (ocrSnapshot != null) {
                        putAll(ocrSnapshot.toMap())
                    } else {
                        // OCR 也失败，用纯文本兜底（总比什么都没有强）
                        val screenText = service.getScreenSummary()
                        if (screenText != null) {
                            put("screen_texts", screenText.replace("\n", "|"))
                            put("nodes", emptyList<Any>())
                        } else {
                            put("ctx", mapOf("app" to "unknown", "page" to "system_blocked"))
                            put("error", "Screen is not accessible (system dialog or locked screen)")
                        }
                    }
                }
            }
            put("keyboard_visible", keyboardVisible)
        }
        return org.json.JSONObject(snapshotMap).toString()
    }

    /**
     * 检测当前是否有软键盘（输入法）弹出。
     * 通过遍历所有无障碍窗口，判断是否存在 TYPE_INPUT_METHOD 类型的窗口。
     */
    private fun isKeyboardVisible(service: ClawAccessibilityService): Boolean {
        return try {
            service.windows?.any { w ->
                w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
            } ?: false
        } catch (e: Exception) {
            Log.w(TAG, "isKeyboardVisible check failed: ${e.message}")
            false
        }
    }
    
    /**
     * 重置已遇到 App 列表（通常在 Session 开始时调用）。
     */
    fun resetEncounteredApps() {
        encounteredApps.clear()
    }
}
