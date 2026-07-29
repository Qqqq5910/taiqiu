package com.apk.claw.android.apps.douyin.utils

import android.graphics.Rect
import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.service.ClawAccessibilityService

object DouyinUiUtils {

    private const val TAG = "DouyinUiUtils"
    private const val TAG_VOICE = "VoiceLiveMic"

    // ── 连线管理面板导航 ─────────────────────────────────────

    /**
     * 从主播直播间打开连线管理面板。
     * 点击"连线"按钮（文本匹配 + 坐标兜底），等待面板弹出。
     * @return true=面板已弹出（检测到 ANCHOR_CONNECT_MANAGEMENT）
     */
    fun openConnectPanel(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ): Boolean {
        var clicked = false
        for (attempt in 1..4) {
            val nodes = service.findNodesByText("连线")
            try {
                val exact = nodes.find { it.text?.toString() == "连线" }
                val node = exact ?: com.apk.claw.android.core.PageUtils.pickVisibleNode(nodes, screenW, screenH)
                if (node != null) {
                    val b = Rect()
                    node.getBoundsInScreen(b)
                    service.performTap(b.centerX(), b.centerY())
                    Log.d(TAG, "openConnectPanel: 文本匹配成功 attempt=$attempt")
                    clicked = true
                    break
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
            Log.d(TAG, "openConnectPanel: attempt=$attempt 未找到，重试")
            Thread.sleep(1500)
        }
        if (!clicked) {
            val fallbackX = (screenW * 0.19).toInt()
            val fallbackY = (screenH * 0.95).toInt()
            Log.d(TAG, "openConnectPanel: 兜底点击 ($fallbackX, $fallbackY)")
            service.performTap(fallbackX, fallbackY)
        }
        Thread.sleep(1500)

        val page = com.apk.claw.android.apps.douyin.DouyinPageDetector.detect(service)
        val ok = page == "anchor_connect_management"
        Log.d(TAG, "openConnectPanel: 面板状态=$page ok=$ok")
        return ok
    }

    /**
     * 在连线管理面板中切换到"申请消息"Tab。
     * 通过 content-desc="申请消息" 的 ActionBar$Tab 定位。
     */
    fun switchToApplyTab(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ): Boolean {
        val nodes = service.findNodesByText("申请消息")
        return try {
            val tab = nodes.find {
                val desc = it.contentDescription?.toString() ?: ""
                val text = it.text?.toString() ?: ""
                desc == "申请消息" || text == "申请消息"
            }
            if (tab != null) {
                val b = Rect()
                tab.getBoundsInScreen(b)
                service.performTap(b.centerX(), b.centerY())
                Log.d(TAG, "switchToApplyTab: 点击成功 bounds=$b")
                Thread.sleep(800)
                true
            } else {
                Log.w(TAG, "switchToApplyTab: 未找到'申请消息'Tab")
                false
            }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 在申请列表上执行下拉刷新手势。
     * RecyclerView(woj) bounds 约 [0,1493][1080,2347]，从顶部向下拉。
     */
    fun pullToRefresh(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ) {
        val listNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_LIST_ID)
        try {
            val listNode = listNodes.firstOrNull()
            val startY: Int
            if (listNode != null) {
                val b = Rect()
                listNode.getBoundsInScreen(b)
                startY = b.top + 50
            } else {
                startY = (screenH * 0.65).toInt()
            }
            val endY = startY + 400
            val midX = screenW / 2
            Log.d(TAG, "pullToRefresh: swipe ($midX, $startY) → ($midX, $endY)")
            service.performSwipe(midX, startY, midX, endY, 500)
            Thread.sleep(1500)
        } finally {
            ClawAccessibilityService.recycleNodes(listNodes)
        }
    }

    /**
     * 关闭连线管理面板，返回主播直播间。
     */
    fun closeConnectPanel(service: ClawAccessibilityService) {
        service.pressBack()
        Thread.sleep(800)
    }

    /**
     * 在子树中按 viewIdResourceName 后缀查找首个匹配后代节点。
     * 用于在 RecyclerView 的某个 child ViewGroup 内精确定位 tv_name / th= 等。
     */
    fun findDescendantById(
        root: android.view.accessibility.AccessibilityNodeInfo,
        idSuffix: String
    ): android.view.accessibility.AccessibilityNodeInfo? {
        val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val rid = node.viewIdResourceName ?: ""
            if (rid.endsWith(idSuffix)) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                queue.add(child)
            }
        }
        return null
    }

    /**
     * 检测当前是否为语音聊天室直播间（2×4 麦位布局）。
     * 语音直播间含有特有的 bgw 节点（主播大头像 / 背景波纹容器），视频直播间无此节点。
     */
    fun isVoiceLiveMode(service: ClawAccessibilityService): Boolean {
        val nodes = service.findNodesById(DouyinResIds.VOICE_LIVE_BG_WAVE_ID)
        val found = nodes.isNotEmpty()
        ClawAccessibilityService.recycleNodes(nodes)
        return found
    }

    /**
     * 获取语音聊天室直播间 2×4 麦位的坐标 Rect 列表（共 8 个，row-major 顺序）。
     *
     * 设计思路（类比 3×3 九宫格检测，但适配 Canvas 渲染）：
     *  - 3×3 视频聊天室用 RecyclerView → 每格有独立无障碍节点 → 按节点尺寸约束识别
     *  - 2×4 语音直播间用 Canvas 绘制 → 无独立格子节点，只有容器节点 dhz
     *  - 因此改为：定位 dhz（[VOICE_LIVE_SEAT_AREA_ID]）推算第 1 行，用屏幕比例推算第 2 行
     *
     * 像素扫描实测（1080×2400 设备，dhz=[0,358][1080,1025]）：
     *   Row 1 中心 y≈902：主播位图标区 y=829-975，位于 dhz 内底部
     *               dhz 相对位置：(902-358)/667 ≈ 0.816
     *   Row 2 中心 y≈1208：连麦位图标区 y=1140-1276，位于 dhz 之外
     *               屏幕相对位置：1208/2400 ≈ 0.503
     *   列：左右各留 screenW/18 边距，4 等分剩余宽度
     *       1080px 屏：margin=60, cellW=240 → 列中心 180, 420, 660, 900
     */
    fun getVoiceLiveMicSlots(service: ClawAccessibilityService, screenW: Int, screenH: Int): List<Rect> {
        // 1. 尝试获取 dhz 容器精确 bounds（用于第 1 行定位）
        val container = getVoiceLiveSeatContainerBounds(service)

        // 2. Row 1：在 dhz 容器内（位于容器底部 0.816 处）
        //    Row 2：位于 dhz 之外，使用屏幕比例（y ≈ screenH × 0.503）
        val row1Y: Int
        val row2Y: Int
        if (container != null) {
            val containerH = (container.bottom - container.top).coerceAtLeast(1)
            row1Y = container.top + (containerH * 0.816).toInt()
            Log.d(TAG_VOICE, "dhz container: top=${container.top} bottom=${container.bottom} row1Y=$row1Y")
        } else {
            row1Y = (screenH * 0.376).toInt()
            Log.w(TAG_VOICE, "dhz not found, using screen-proportional fallback row1Y=$row1Y")
        }
        row2Y = (screenH * 0.503).toInt()

        // 3. 列：左右各留 1/18 屏宽边距，4 等分剩余宽度
        val leftMargin = screenW / 18
        val cellW = (screenW - 2 * leftMargin) / 4
        val halfH = (screenH * 0.028).toInt().coerceAtLeast(50)

        val slots = mutableListOf<Rect>()
        for (row in 0..1) {
            val centerY = if (row == 0) row1Y else row2Y
            for (col in 0..3) {
                val centerX = leftMargin + cellW / 2 + col * cellW
                slots.add(Rect(centerX - cellW / 2, centerY - halfH, centerX + cellW / 2, centerY + halfH))
            }
        }
        Log.d(TAG_VOICE, "2x4 slots: row1Y=$row1Y row2Y=$row2Y cellW=$cellW halfH=$halfH slots=${slots.size}")
        return slots
    }

    /** 获取语音直播间麦位容器（dhz）的屏幕绝对坐标，不可用时返回 null */
    private fun getVoiceLiveSeatContainerBounds(service: ClawAccessibilityService): Rect? {
        val nodes = service.findNodesById(DouyinResIds.VOICE_LIVE_SEAT_AREA_ID)
        return try {
            val node = nodes.firstOrNull() ?: return null
            val b = Rect()
            node.getBoundsInScreen(b)
            if (b.width() > 200 && b.height() > 200) b else null
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

    /**
     * 检测并提取抖音直播间 9 宫格聊天室的麦位格子。
     * 采用 3x3 矩阵约束逻辑，排除非麦位干扰项。
     */
    fun getChatroomMicSlots(service: ClawAccessibilityService, screenW: Int, screenH: Int): List<Rect> {
        val potentialSlots = mutableListOf<Rect>()
        val micArea = Rect(0, (screenH * 0.2).toInt(), screenW, (screenH * 0.8).toInt())
        val root = service.rootWithPrefetch ?: return emptyList()

        try {
            service.traverseScreenDFS(root, Rect(0, 0, screenW, screenH), 0) { _, bounds, _ ->
                if (Rect.intersects(bounds, micArea)) {
                    val w = bounds.width()
                    val h = bounds.height()
                    // 识别格子：宽度约为 1/3 屏幕宽，高度在一定范围内
                    if (w in (screenW / 3 - 50)..(screenW / 3 + 50) &&
                        h in (screenH / 10)..(screenH / 4)) {
                        potentialSlots.add(Rect(bounds))
                    }
                }
                true
            }
        } finally {
            try { root.recycle() } catch (e: Exception) {}
        }

        // 1. 格子去重
        val uniqueSlots = mutableListOf<Rect>()
        for (rect in potentialSlots) {
            val isDuplicate = uniqueSlots.any {
                Math.abs(it.centerX() - rect.centerX()) < 20 &&
                Math.abs(it.centerY() - rect.centerY()) < 20
            }
            if (!isDuplicate) uniqueSlots.add(rect)
        }
        
        // 2. 按 Y 轴升序排序
        uniqueSlots.sortBy { it.top }

        // 3. 3x3 网格过滤逻辑：按行分组，只取前 3 行，每行取前 3 个
        val rows = mutableListOf<MutableList<Rect>>()
        for (slot in uniqueSlots) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null || Math.abs(slot.top - lastRow[0].top) > 100) {
                rows.add(mutableListOf(slot))
            } else {
                lastRow.add(slot)
            }
        }

        // 4. 最终只保留 3x3 范围内的格子
        val finalSlots = rows.take(3).flatMap { row -> 
            row.sortBy { it.left } // 行内按 X 轴排序
            row.take(3) 
        }
        
        return finalSlots
    }

    /**
     * 判断当前是否为 9 宫格聊天室模式
     */
    fun isChatroomMode(service: ClawAccessibilityService, screenW: Int, screenH: Int): Boolean {
        // 如果能识别出至少 4 个符合规则的格子，则认为是聊天室模式
        return getChatroomMicSlots(service, screenW, screenH).size >= 4
    }

    /**
     * 获取语音聊天室 2×4 麦位的**像素分析用**坐标 Rect 列表。
     *
     * 与 [getVoiceLiveMicSlots] 相比，纵向范围更大（覆盖头像 + 昵称），
     * 用于像素比对时区分"空位占位图"和"真实头像+昵称"。
     * 不影响原方法（原方法的小 Rect 仍用于 A11Y 扫描和点击定位）。
     */
    fun getVoiceLiveMicSlotsForPixelAnalysis(
        service: ClawAccessibilityService, screenW: Int, screenH: Int
    ): List<Rect> {
        val container = getVoiceLiveSeatContainerBounds(service)

        val row1Y: Int
        val row2Y: Int
        if (container != null) {
            val containerH = (container.bottom - container.top).coerceAtLeast(1)
            row1Y = container.top + (containerH * 0.816).toInt()
        } else {
            row1Y = (screenH * 0.376).toInt()
        }
        row2Y = (screenH * 0.503).toInt()

        val leftMargin = screenW / 18
        val cellW = (screenW - 2 * leftMargin) / 4
        val halfH = (screenH * 0.06).toInt().coerceAtLeast(100)

        val slots = mutableListOf<Rect>()
        for (row in 0..1) {
            val centerY = if (row == 0) row1Y else row2Y
            for (col in 0..3) {
                val centerX = leftMargin + cellW / 2 + col * cellW
                slots.add(Rect(centerX - cellW / 2, centerY - halfH, centerX + cellW / 2, centerY + halfH))
            }
        }
        Log.d(TAG_VOICE, "2x4 pixel-analysis slots: row1Y=$row1Y row2Y=$row2Y cellW=$cellW halfH=$halfH")
        return slots
    }
}
