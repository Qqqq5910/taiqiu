package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.tool.impl.InputTextTool
import java.util.*

/**
 * 抖音搜索工具。
 *
 * 流程：
 * 1. 点击「搜索」入口
 * 2. 在搜索框输入关键词
 * 3. 点击「搜索」执行
 * 4. 遍历搜索结果列表（id/cj），抓取各条目文字内容
 * 5. 支持翻页加载更多结果
 */
class SearchTool : BaseTool() {

    companion object {
        private const val TAG = "SearchTool"
        private const val DEFAULT_MAX_RESULTS = 5
        private const val LOAD_WAIT_MS = 1500L
        private const val MAX_LOAD_ATTEMPTS = 20
    }

    private data class SearchResult(
        val type: String, // "视频", "直播", "用户", "综合"
        val summary: String,
        val x: Int,
        val y: Int
    )

    override fun getName() = "dy_search"
    override fun getDisplayName() = "抖音-搜索内容"

    override fun getDescriptionEN() =
        "Search for keywords/questions on Douyin and retrieve a list of search results. " +
        "Returns descriptions of videos, users, or other content found. " +
        "Parameters: query (string, required), max_results (int, default 5), type (string, default '视频'). " +
        "Search types: 综合, 主页, 视频, 用户, 音乐, 直播, 地点."

    override fun getDescriptionCN() =
        "在抖音上搜索关键词或问题，并获取搜索结果列表。\n" +
        "返回搜到的视频描述、用户、图文等内容的文字摘要。\n" +
        "参数：\n" +
        "  query: 搜索关键词或问题 (必填)\n" +
        "  max_results: 获取结果条数 (默认 5)\n" +
        "  type: 搜索类型 (默认 '视频')。支持：综合、主页、视频、用户、音乐、直播、地点。"

    override fun getParameters() = listOf(
        ToolParameter("query", "string", "搜索关键词或问题", true),
        ToolParameter("max_results", "number", "获取搜索结果的最大条数 (默认 5)", false),
        ToolParameter("type", "string", "搜索结果分类：综合、主页、视频、用户、音乐、直播、地点 (默认 '视频')", false)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val query = params["query"] as? String ?: return ToolResult.error("缺少搜索关键词 query")
        val maxResults = (params["max_results"] as? Number)?.toInt() ?: DEFAULT_MAX_RESULTS
        val searchType = params["type"] as? String ?: "视频"

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        // 1. 点击「搜索」按钮 (通常在首页右上角)
        if (!clickSearchEntry(service)) {
            return ToolResult.error("未找到搜索入口或点击失败")
        }
        Thread.sleep(1000)

        // 2. 输入搜索词
        if (!inputQuery(service, query)) {
            return ToolResult.error("无法在搜索框中输入文字")
        }
        Thread.sleep(500)

        // 3. 点击「搜索」执行搜索
        if (!clickDoSearch(service)) {
            return ToolResult.error("点击搜索执行按钮失败")
        }
        Thread.sleep(1000) // 稍等加载

        // 3.5 切换搜索 Tab 类型
        if (!switchSearchTab(service, searchType)) {
            Log.w(TAG, "切换到搜索 Tab [$searchType] 第一次尝试失败，等待 5s 后重试...")
            Thread.sleep(5000)
            if (!switchSearchTab(service, searchType)) {
                Log.e(TAG, "切换到搜索 Tab [$searchType] 第二次尝试依然失败，继续在当前页面收集结果")
            } else {
                Log.d(TAG, "重试切换 Tab 成功，等待内容加载...")
                waitForResultsToLoad(service)
            }
        } else {
            // 关键：切换 Tab 后多等一会儿，确保内容加载出来
            Log.d(TAG, "等待 Tab 内容加载...")
            waitForResultsToLoad(service)
        }

        // 4. 收集搜索结果
        val results = collectSearchResults(service, maxResults)

        if (results.isEmpty()) {
            return ToolResult.error("未找到任何搜索结果")
        }

        return ToolResult.success(mapOf(
            "query"      to query,
            "count"      to results.size,
            "results"    to results.mapIndexed { i, res ->
                buildMap<String, Any?> {
                    put("index",   i + 1)
                    put("type",    res.type)
                    put("summary", res.summary)
                    if (res.x != -1 && res.y != -1) {
                        put("tap", "tap(x=${res.x}, y=${res.y})")
                    }
                }
            },
        ))
    }

    private fun clickSearchEntry(service: ClawAccessibilityService): Boolean {
        Log.d(TAG, "[Step1] 正在查找搜索入口...")
        
        // 优先通过 ID 查找
        val idNodes = service.findNodesById(DouyinResIds.SEARCH_ENTRY_ID)
        val targetById = idNodes.find { node ->
            val b = Rect()
            node.getBoundsInScreen(b)
            b.width() > 0 && b.height() > 0
        }
        
        if (targetById != null) {
            Log.d(TAG, "找到搜索入口 ID: ${DouyinResIds.SEARCH_ENTRY_ID}")
            val result = service.clickNode(targetById)
            ClawAccessibilityService.recycleNodes(idNodes)
            return result
        }
        ClawAccessibilityService.recycleNodes(idNodes)
        
        // 兜底：通过文本查找
        Log.w(TAG, "未找到搜索入口 ID，尝试通过文本查找...")
        val nodes = service.findNodesByText("搜索")
        val target = nodes.find { node ->
            val b = Rect()
            node.getBoundsInScreen(b)
            // 首页搜索入口通常在顶部 (y < 15%)，且通常在右侧
            b.top < service.getScreenHeight() * 0.15 && b.left > service.getScreenWidth() * 0.5
        }
        return if (target != null) {
            val result = service.clickNode(target)
            nodes.forEach { it.recycle() }
            result
        } else {
            // 兜底：如果没找到右侧的，找任意顶部的
            val fallback = nodes.find { node ->
                val b = Rect()
                node.getBoundsInScreen(b)
                b.top < service.getScreenHeight() * 0.2
            }
            val res = if (fallback != null) service.clickNode(fallback) else false
            nodes.forEach { it.recycle() }
            res
        }
    }

    private fun inputQuery(service: ClawAccessibilityService, query: String): Boolean {
        Log.d(TAG, "[Step2] 正在输入搜索词: $query")
        // 等待输入框出现
        var inputNode: AccessibilityNodeInfo? = null
        for (i in 0 until 5) {
            val nodes = service.findNodesById(DouyinResIds.SEARCH_INPUT_ID)
            if (nodes.isNotEmpty()) {
                inputNode = nodes[0]
                nodes.drop(1).forEach { it.recycle() }
                break
            }
            ClawAccessibilityService.recycleNodes(nodes)
            Thread.sleep(500)
        }
        
        if (inputNode == null) return false
        val result = service.setNodeText(inputNode, query)
        inputNode.recycle()
        return result
    }

    private fun clickDoSearch(service: ClawAccessibilityService): Boolean {
        Log.d(TAG, "[Step3] 正在点击搜索执行按钮...")
        // 这里寻找文字为「搜索」的按钮，通常位于搜索框右侧
        val nodes = service.findNodesByText("搜索")
        val target = nodes.find { node ->
            val b = Rect()
            node.getBoundsInScreen(b)
            // 搜索页面的执行按钮通常在顶部右侧
            b.top < service.getScreenHeight() * 0.3 && b.left > service.getScreenWidth() * 0.7
        }
        
        val result = if (target != null) {
            val b = Rect()
            target.getBoundsInScreen(b)
            service.performTap(b.centerX(), b.centerY())
        } else {
            // 兜底：尝试点击回车键
            Log.w(TAG, "未找到搜索执行按钮，尝试发送回车键")
            service.sendKeyEvent(66) // KEYCODE_ENTER
        }
        nodes.forEach { it.recycle() }
        Thread.sleep(800) // 缩短搜索后的等待，让 Tab 尽快出现
        return result
    }

    private fun switchSearchTab(service: ClawAccessibilityService, tabName: String): Boolean {
        if (tabName == "综合" || tabName.isEmpty()) return true

        Log.d(TAG, "[Step3.5] 尝试切换到搜索 Tab: $tabName")
        
        // 增加重试逻辑，支持水平滑动查找 Tab
        for (attempt in 0 until 10) {
            // 1. 获取容器信息，用于可见性判断和滑动坐标
            val containers = service.findNodesById("com.ss.android.ugc.aweme:id/wn4") // HorizontalScrollView
            val container = containers.firstOrNull()
            val containerRect = Rect()
            if (container != null) {
                container.getBoundsInScreen(containerRect)
            } else {
                // 兜底：使用屏幕上半部分
                containerRect.set(0, (service.getScreenHeight() * 0.1).toInt(), 
                                service.getScreenWidth(), (service.getScreenHeight() * 0.2).toInt())
            }
            ClawAccessibilityService.recycleNodes(containers)

            // 2. 查找目标 Tab 节点
            val nodes = service.findNodesByText(tabName)
            val targetNode = nodes.find { node ->
                val b = Rect()
                node.getBoundsInScreen(b)
                val isTabWidget = node.className?.contains("Button") == true || 
                                 node.className?.contains("TextView") == true ||
                                 node.parent?.className?.contains("ActionBar\$Tab") == true
                
                // 在容器 Y 轴范围内且高度有效
                b.centerY() > containerRect.top && b.centerY() < containerRect.bottom && 
                b.height() > 0 && isTabWidget
            }

            if (targetNode != null) {
                val b = Rect()
                targetNode.getBoundsInScreen(b)
                
                // 关键修正：检查是否真正可见 (left < right 且在容器范围内)
                val isVisible = b.left < b.right && 
                                b.left >= containerRect.left && 
                                b.right <= containerRect.right

                if (isVisible) {
                    Log.d(TAG, "找到 Tab [$tabName] (坐标: ${b.toShortString()}, 容器: ${containerRect.toShortString()})，准备点击...")
                    try {
                        // 检查是否已经选中
                        var isSelected = targetNode.isSelected
                        if (!isSelected) {
                            // 尝试检查父节点
                            var temp: AccessibilityNodeInfo? = targetNode.parent
                            var depth = 0
                            while (!isSelected && temp != null && depth < 3) {
                                isSelected = temp.isSelected
                                val next = temp.parent
                                temp.recycle()
                                temp = next
                                depth++
                            }
                            temp?.recycle()
                        }

                        if (isSelected) {
                            Log.d(TAG, "Tab [$tabName] 已处于选中状态")
                            nodes.forEach { it.recycle() }
                            return true
                        } else {
                            service.performTap(b.centerX(), b.centerY())
                            Thread.sleep(1200) // 点击后多等一会儿
                            nodes.forEach { it.recycle() }
                            return true
                        }
                    } finally {
                        // recycle handled
                    }
                } else {
                    Log.w(TAG, "找到 Tab [$tabName] 但被裁剪或在屏幕外 (坐标: ${b.toShortString()}, 容器: ${containerRect.toShortString()})，需要滑动...")
                }
            }
            
            // 3. 没找到或不可见，执行水平滑动
            ClawAccessibilityService.recycleNodes(nodes)
            
            val tabY = containerRect.centerY()
            // 确保滑动起始点在容器内部
            val startX = (containerRect.right * 0.9).toInt()
            val endX = (containerRect.left + containerRect.width() * 0.1).toInt()
            
            Log.w(TAG, "尝试向左滑动展示更多 Tab (Step ${attempt + 1}): y=$tabY, x=$startX->$endX")
            service.performSwipe(startX, tabY, endX, tabY, 600)
            Thread.sleep(1000)
        }

        Log.e(TAG, "多次尝试后仍未找到 Tab [$tabName]")
        return false
    }

    private fun collectSearchResults(service: ClawAccessibilityService, maxCount: Int): List<SearchResult> {
        Log.d(TAG, "[Step4] 开始收集搜索结果 (目标 $maxCount 条)...")
        val allFoundList = mutableListOf<SearchResult>()
        val seenSummaries = LinkedHashSet<String>()
        var scrollAttempts = 0
        
        // 黑名单文字
        val blackList = listOf("搜索结果为空", "前往综合结果", "相关搜索", "加载中", "换一批", "更多相关")

        // 最坏情况每次滑动只露出一条新内容，所以最多滑 maxCount 次
        while (allFoundList.size < maxCount && scrollAttempts < maxCount) {
            // 确保加载出内容
            waitForResultsToLoad(service)

            val currentPageResults = mutableListOf<SearchResult>()
            val allListNodes = service.findNodesById(DouyinResIds.SEARCH_RESULT_LIST_ID)
            
            var listNodes = allListNodes.filter { node ->
                val b = Rect()
                node.getBoundsInScreen(b)
                b.width() > 0 && b.height() > 0 && b.left < service.getScreenWidth() && b.right > 0
            }

            if (listNodes.isNotEmpty()) {
                val listNode = listNodes[0]
                val childCount = listNode.childCount
                for (i in 0 until childCount) {
                    val child = listNode.getChild(i) ?: continue
                    val contentSummary = extractTextFromSubtree(child).trim()
                    
                    if (contentSummary.length > 5 && !blackList.any { contentSummary.contains(it) } && seenSummaries.add(contentSummary)) {
                        val childBounds = Rect()
                        child.getBoundsInScreen(childBounds)
                        
                        val type = when {
                            contentSummary.contains("直播") || contentSummary.contains("进入直播间") -> "直播"
                            contentSummary.contains("粉丝") || contentSummary.contains("关注") -> "用户"
                            else -> "视频"
                        }
                        currentPageResults.add(SearchResult(type, contentSummary, childBounds.centerX(), childBounds.centerY()))
                    }
                    child.recycle()
                }
                ClawAccessibilityService.recycleNodes(listNodes)
            }

            // 如果这一页找到了新内容
            if (currentPageResults.isNotEmpty()) {
                // 关键点：如果后续还需要滑动，那么当前这一页的所有坐标在滑动后都会失效。
                // 我们先把之前收集到的所有结果的坐标清空（因为它们肯定被滑走了）
                if (allFoundList.isNotEmpty()) {
                    for (i in allFoundList.indices) {
                        // 将之前结果的坐标设为无效
                        allFoundList[i] = allFoundList[i].copy(x = -1, y = -1)
                    }
                }
                allFoundList.addAll(currentPageResults)
            }

            if (allFoundList.size >= maxCount) break

            // 翻页
            Log.d(TAG, "翻页中...")
            val screenW = service.getScreenWidth()
            val screenH = service.getScreenHeight()
            service.performSwipe(screenW / 2, (screenH * 0.8).toInt(), screenW / 2, (screenH * 0.3).toInt(), 500)
            // 滑动后强制等待 800ms，让旧内容消失，避免 waitForResultsToLoad 立即返回旧数据
            Thread.sleep(800)
            scrollAttempts++
        }

        return allFoundList
    }

    /**
     * 核心优化：轮询等待搜索结果列表加载出内容
     */
    private fun waitForResultsToLoad(service: ClawAccessibilityService): Boolean {
        for (i in 1..MAX_LOAD_ATTEMPTS) {
            val nodes = service.findNodesById(DouyinResIds.SEARCH_RESULT_LIST_ID)
            val listNode = nodes.find { node ->
                val b = Rect()
                node.getBoundsInScreen(b)
                // 确保列表节点在屏幕内且有效
                b.width() > 0 && b.height() > 0 && b.top < service.getScreenHeight()
            }
            
            val hasContent = listNode != null && listNode.childCount > 0
            ClawAccessibilityService.recycleNodes(nodes)

            if (hasContent) {
                if (i > 1) Log.d(TAG, "内容加载成功，耗时约为 ${(i-1) * LOAD_WAIT_MS}ms")
                return true
            }
            
            Log.d(TAG, "内容尚未加载 (第 $i/$MAX_LOAD_ATTEMPTS 次尝试)，等待 ${LOAD_WAIT_MS}ms...")
            Thread.sleep(LOAD_WAIT_MS)
        }
        Log.w(TAG, "等待超时，内容仍未加载完成")
        return false
    }

    private fun extractTextFromSubtree(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        val queue: Queue<AccessibilityNodeInfo> = LinkedList()
        queue.add(root)

        val visited = mutableSetOf<String>()

        while (queue.isNotEmpty()) {
            val node = queue.poll() ?: continue
            val text = node.text?.toString() ?: ""
            val desc = node.contentDescription?.toString() ?: ""

            if (text.isNotEmpty() && visited.add("T:$text")) {
                sb.append(text).append(" ")
            }
            if (desc.isNotEmpty() && visited.add("D:$desc")) {
                sb.append(desc).append(" ")
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) queue.add(child)
            }
            // 不要在这里回收 root，因为它是从外部传入的且调用方可能在循环中使用其索引
            if (node != root) node.recycle()
        }
        return sb.toString()
    }
}
