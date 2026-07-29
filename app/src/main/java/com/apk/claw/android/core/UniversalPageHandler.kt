package com.apk.claw.android.core

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 通用页面语义提取 Handler。
 * 
 * 移植自 swarmclaw-fb 的 UniversalPageStateExtractor，
 * 返回 JSON 结构的数据：包含 content 和 interactive_elements。
 */
object UniversalPageHandler : PageHandler {

    private const val TAG = "UniversalHandler"
    private const val MAX_NODES = 5000
    private const val MAX_CONTENT = 300
    private const val MAX_INTERACTIVE = 500

    data class InteractiveElement(
        val text: String,
        val desc: String,
        val cx: Int,
        val cy: Int,
        val rect: Rect,
        val editable: Boolean
    )

    override fun extract(
        service: ClawAccessibilityService,
        pageType: String,
    ): Map<String, Any?> {
        var lastHash: Int? = null
        var lastResult: Map<String, Any?>? = null

        for (i in 1..8) {
            val currentResult = extractOnce(service)
            val currentHash = computeStructuralHash(currentResult)
            
            if (lastHash != null && currentHash == lastHash) {
                Log.d(TAG, "Extraction structurally stable at attempt $i")
                return currentResult
            }
            lastHash = currentHash
            lastResult = currentResult
            if (i < 8) {
                Log.d(TAG, "Extraction structurally not stable, waiting 300ms (attempt $i/8)")
                try { Thread.sleep(300) } catch (_: Exception) {}
            }
        }
        Log.w(TAG, "Extraction not stable after 8 attempts, returning last result")
        return lastResult ?: emptyMap()
    }

    /**
     * 执行系统级物理动作（点击、滑动、返回等），并智能等待 UI 响应及静止。
     * 底层结合了 AccessibilityEvent 起步监听和骨架 Hash 防抖，
     * 是彻底替代外部 Thread.sleep(WAIT_MS) 的终极方案。
     */
    fun actionAndWait(
        service: ClawAccessibilityService,
        action: () -> Unit
    ): Map<String, Any?> {
        // 1. 开始底层事件监听
        service.startObservation()
        
        // 2. 触发操作
        action()
        
        // 3. 智能起步等待 (最多 500ms)
        // 只要收到 IN_PAGE 或更高优先级的事件，就立刻打破僵局，进入下阶段的防抖！
        for (i in 1..10) {
            try { Thread.sleep(50) } catch (_: Exception) {}
            if (service.observedCategory != ClawAccessibilityService.UIChangeCategory.NONE) {
                Log.d(TAG, "Action triggered UI event: ${service.observedCategory}. Breaking start-buffer early.")
                break
            }
        }
        
        // 4. 清理监听器
        service.stopObservation()
        
        // 5. 移交标准防抖机制
        return extract(service, "auto")
    }

    private fun computeStructuralHash(result: Map<String, Any?>): Int {
        val nodes = (result["nodes"] as? List<*>)?.filterIsInstance<Map<String, Any>>() ?: emptyList()
        val builder = java.lang.StringBuilder()
        for (node in nodes) {
            val text = (node["text"] as? String) ?: ""
            val desc = (node["desc"] as? String) ?: ""
            
            // 【核心修复】：过滤掉滚动的弹幕、评论和视频标题
            // 只有抖音的导航结构控件（带有“按钮”描述）才参与骨架哈希
            if (desc.contains("按钮") || text in listOf("首页", "推荐", "我", "消息", "同城", "商城")) {
                builder.append(text).append("|").append(desc).append(";")
            }
        }
        return builder.toString().hashCode()
    }

    private fun extractOnce(service: ClawAccessibilityService): Map<String, Any?> {

        val windows = try { service.windows } catch (e: Exception) { null }
        if (windows.isNullOrEmpty()) return emptyMap()

        var maxW = service.resources.displayMetrics.widthPixels
        var maxH = service.resources.displayMetrics.heightPixels
        for (w in windows) {
            val r = w.root ?: continue
            val b = Rect()
            r.getBoundsInScreen(b)
            if (b.right > maxW) maxW = b.right
            if (b.bottom > maxH) maxH = b.bottom
        }
        val screenRect = Rect(0, 0, maxW, maxH)
        val contentSet = LinkedHashSet<String>()
        val interactives = mutableListOf<InteractiveElement>()
        val classTally = mutableMapOf<String, Int>()

        for (window in windows) {
            // 智能过滤系统窗口：状态栏/导航栏等纯展示的系统窗口不需要提取，
            // 但系统权限弹窗（如"是否允许打开抖音"）在某些 ROM 上也是 TYPE_SYSTEM，
            // 如果包含可点击节点就保留，避免误伤。
            if (window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) {
                val sysRoot = window.root
                if (sysRoot == null || !hasClickableDescendant(sysRoot)) {
                    sysRoot?.recycle()
                    continue
                }
                sysRoot.recycle()
            }
            val root = window.root ?: continue
            service.traverseScreenDFS(root, screenRect, MAX_NODES) { node, bounds, _ ->
                val className = node.className?.toString() ?: "UNKNOWN"
                classTally[className] = classTally.getOrDefault(className, 0) + 1

                // DFS 智能剪枝：遇到高频重绘的视频/进度条等组件，拒绝深入其子节点，极大幅度减少 IPC 通信
                val descend = !(className == "android.widget.ProgressBar" || 
                                className == "android.widget.SeekBar" || 
                                className == "android.view.SurfaceView" || 
                                className == "android.view.TextureView")

                // 只处理有实际尺寸的节点
                if (bounds.width() > 0 && bounds.height() > 0) {
                    // 过滤掉全屏的透明遮罩（例如抖音的“暂停视频”全屏按钮，如果它被标记为不可见的话）
                    val isFullScreen = bounds.width() >= screenRect.width() * 0.9f && bounds.height() >= screenRect.height() * 0.9f
                    if (isFullScreen && !node.isVisibleToUser) {
                        return@traverseScreenDFS descend
                    }
                    val text = node.text?.toString()?.trim() ?: ""
                    val desc = node.contentDescription?.toString()?.trim() ?: ""

                    if (text.isNotEmpty()) {
                        contentSet.add(text)
                    }
                    if (desc.isNotEmpty() && desc != text) {
                        contentSet.add(desc)
                    }

                    // 交互元素收集（包含有文本的普通节点和无文本但可点击的节点）
                    val isInteractive = node.isClickable || node.isCheckable || node.isScrollable || node.isEditable
                    
                    if (text.isNotEmpty() || desc.isNotEmpty()) {
                        if (interactives.size < MAX_INTERACTIVE) {
                            interactives.add(InteractiveElement(text, desc, bounds.centerX(), bounds.centerY(), bounds, if (isInteractive) node.isEditable else false))
                        }
                    }
                }
                return@traverseScreenDFS descend
            }
            try { root.recycle() } catch (_: Exception) {}
        }

        // Log class tally to find what is not being pruned
        val tallyStr = classTally.entries.sortedByDescending { it.value }.take(10).joinToString { "${it.key}:${it.value}" }
        Log.d(TAG, "Class tally: $tallyStr")

        // 截断 content
        val contentList = contentSet.take(MAX_CONTENT)

        // 去重 interactive_elements
        val seen = HashSet<String>()
        val dedupedInteractives = interactives.filter { el ->
            val key = "${el.cx}_${el.cy}"
            if (seen.contains(key)) {
                false
            } else {
                seen.add(key)
                true
            }
        }

        Log.d(TAG, "extracted content=${contentList.size} interactives=${dedupedInteractives.size}")

        // 构建 nodes 列表
        val nodes = dedupedInteractives.map { el ->
            val map = mutableMapOf<String, Any>()
            if (el.text.isNotEmpty()) map["text"] = el.text
            if (el.desc.isNotEmpty()) map["desc"] = el.desc
            map["c"] = listOf(el.cx, el.cy)
            map["b"] = listOf(el.rect.left, el.rect.top, el.rect.right, el.rect.bottom)
            if (el.editable) map["editable"] = true
            map
        }

        val screenTexts = contentList.joinToString("|")

        return mapOf(
            "screen_texts" to screenTexts,
            "nodes" to nodes
        )
    }
    /**
     * 轻量级检测：系统窗口的根节点下是否存在可点击/可勾选的后代节点。
     * 用于判断 TYPE_SYSTEM 窗口是否是权限弹窗（有按钮）还是状态栏（纯展示）。
     * 为了性能只做浅层遍历（最多 50 个节点）。
     */
    private fun hasClickableDescendant(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 50) {
            val node = queue.removeFirst()
            visited++
            if (node.isClickable || node.isCheckable) {
                return true
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                queue.add(child)
            }
        }
        return false
    }
}
