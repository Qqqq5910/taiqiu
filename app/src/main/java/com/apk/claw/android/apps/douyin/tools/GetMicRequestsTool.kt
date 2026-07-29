package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.utils.DouyinUiUtils
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

class GetMicRequestsTool : BaseTool() {

    companion object {
        private const val TAG = "GetMicRequests"
        private const val MAX_SCROLL_ROUNDS = 20
    }

    private data class MicRequest(val username: String, val relation: String, val time: String)

    override fun getName() = "dy_get_mic_requests"
    override fun getDisplayName() = "抖音-获取连线申请列表"

    override fun getDescriptionCN() =
        "获取当前所有申请上麦的用户列表（仅普通连线）及麦位状态。仅限主播端使用。"

    override fun getDescriptionEN() =
        "Get the list of users requesting to join the mic (normal connection only) and current mic slot status. Anchor-side only."

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        // Step 1: 确保在主播直播间
        var page = DouyinPageDetector.detect(service)
        if (page == "anchor_connect_management") {
            service.pressBack()
            Thread.sleep(800)
            page = DouyinPageDetector.detect(service)
        }
        if (page != "anchor_live_room") {
            return ToolResult.error(
                "此工具仅限主播端使用（当前页面: $page）。" +
                "如果在观众直播间，麦位信息已包含在 page_state 中（mic_users / mic_user_count / empty_slot_count / connection_status），" +
                "无需调用此工具，直接读取 page_state 即可汇报。"
            )
        }

        // Step 2: 收集麦位状态
        val micStatus = collectMicStatus(service, screenW, screenH)
        Log.i(TAG, "麦位状态: $micStatus")

        // Step 3: 打开连线管理面板
        if (!DouyinUiUtils.openConnectPanel(service, screenW, screenH)) {
            return ToolResult.error("打开连线管理面板失败")
        }

        // Step 4: 切换到申请消息Tab
        if (!DouyinUiUtils.switchToApplyTab(service, screenW, screenH)) {
            DouyinUiUtils.closeConnectPanel(service)
            return ToolResult.error("切换到申请消息Tab失败")
        }

        // Step 5: 下拉刷新
        DouyinUiUtils.pullToRefresh(service, screenW, screenH)

        // Step 6: 滚动收集所有申请
        val resultList = collectAllRequests(service, screenW, screenH)
        Log.i(TAG, "共收集到 ${resultList.size} 个申请")

        // Step 7: 关闭面板
        DouyinUiUtils.closeConnectPanel(service)

        val available = (micStatus["available"] as? Int) ?: 0
        return ToolResult.success(mapOf(
            "requests" to resultList.map {
                mapOf("username" to it.username, "relation" to it.relation, "time" to it.time)
            },
            "request_count" to resultList.size,
            "mic_status" to micStatus,
            "message" to "当前有${resultList.size}个用户正在申请上麦，麦位剩余${available}个空位"
        ))
    }

    private fun collectAllRequests(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ): List<MicRequest> {
        val seenNames = mutableSetOf<String>()
        val resultList = mutableListOf<MicRequest>()

        for (round in 0 until MAX_SCROLL_ROUNDS) {
            val newCountBefore = resultList.size
            val recyclerNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_LIST_ID)
            try {
                val recycler = recyclerNodes.firstOrNull()
                if (recycler == null) {
                    Log.w(TAG, "round=$round RecyclerView 未找到")
                    break
                }

                val childCount = recycler.childCount
                for (i in 0 until childCount) {
                    val child = recycler.getChild(i) ?: continue
                    try {
                        val rid = child.viewIdResourceName ?: ""
                        if (rid.endsWith("s=q") || rid.endsWith("2no")) continue

                        val nameNode = DouyinUiUtils.findDescendantById(child, "tv_name")
                        val username = nameNode?.text?.toString() ?: continue
                        if (username.isEmpty() || !seenNames.add(username)) continue

                        val relationNode = DouyinUiUtils.findDescendantById(child, "2n2")
                        val relation = relationNode?.text?.toString() ?: ""

                        val timeNode = DouyinUiUtils.findDescendantById(child, "27q")
                        val time = timeNode?.text?.toString() ?: ""

                        resultList.add(MicRequest(username, relation, time))
                        Log.d(TAG, "round=$round 发现申请: $username relation=$relation time=$time")
                    } finally {
                        try { child.recycle() } catch (_: Exception) {}
                    }
                }
            } finally {
                ClawAccessibilityService.recycleNodes(recyclerNodes)
            }

            // 检查是否到底
            val hintNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_BOTTOM_HINT_ID)
            val reachedBottom = hintNodes.isNotEmpty()
            ClawAccessibilityService.recycleNodes(hintNodes)
            if (reachedBottom) {
                Log.d(TAG, "round=$round 检测到底部哨兵，停止滚动")
                break
            }

            if (resultList.size == newCountBefore) {
                Log.d(TAG, "round=$round 无新增数据，停止滚动")
                break
            }

            // 向上滑动以加载更多（手指从下往上）
            val listNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_LIST_ID)
            try {
                val listNode = listNodes.firstOrNull()
                val midX = screenW / 2
                val startY: Int
                val endY: Int
                if (listNode != null) {
                    val b = Rect()
                    listNode.getBoundsInScreen(b)
                    startY = b.bottom - 50
                    endY = b.top + 50
                } else {
                    startY = (screenH * 0.9).toInt()
                    endY = (screenH * 0.6).toInt()
                }
                service.performSwipe(midX, startY, midX, endY, 500)
            } finally {
                ClawAccessibilityService.recycleNodes(listNodes)
            }
            Thread.sleep(800)
        }

        return resultList
    }

    private fun collectMicStatus(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int
    ): Map<String, Any> {
        val isVoiceLive = DouyinUiUtils.isVoiceLiveMode(service)
        val isChatroom = if (isVoiceLive) false else DouyinUiUtils.isChatroomMode(service, screenW, screenH)

        val totalSlots: Int
        val micUsers = mutableListOf<String>()
        val emptyCount: Int

        when {
            isVoiceLive -> {
                totalSlots = 8
                val slots = DouyinUiUtils.getVoiceLiveMicSlots(service, screenW, screenH)
                val root = service.rootWithPrefetch
                if (root != null) {
                    try {
                        for (slot in slots) {
                            var name = ""
                            service.traverseScreenDFS(root, Rect(0, 0, screenW, screenH), 0) { node, bounds, _ ->
                                if (slot.contains(bounds)) {
                                    val text = (node.text ?: node.contentDescription)?.toString() ?: ""
                                    if (text.isNotEmpty() && text.length < 20
                                        && text != "主持"
                                        && !text.contains("榜")
                                        && !text.contains("按钮")
                                        && !text.contains("加入连线")
                                        && !text.contains("邀请连线")
                                    ) {
                                        name = text; return@traverseScreenDFS false
                                    }
                                }
                                true
                            }
                            if (name.isNotEmpty()) micUsers.add(name)
                        }
                    } finally {
                        try { root.recycle() } catch (_: Exception) {}
                    }
                }
                emptyCount = totalSlots - micUsers.size
            }
            isChatroom -> {
                totalSlots = 9
                val slots = DouyinUiUtils.getChatroomMicSlots(service, screenW, screenH)
                val root = service.rootWithPrefetch
                if (root != null) {
                    try {
                        for (slot in slots) {
                            var name = ""
                            service.traverseScreenDFS(root, Rect(0, 0, screenW, screenH), 0) { node, bounds, _ ->
                                if (slot.contains(bounds)) {
                                    val text = (node.text ?: node.contentDescription)?.toString() ?: ""
                                    if (text.isNotEmpty() && text.length < 20
                                        && text != "主持"
                                        && !text.contains("榜")
                                        && !text.contains("按钮")
                                    ) {
                                        name = text; return@traverseScreenDFS false
                                    }
                                }
                                true
                            }
                            if (name.isNotEmpty()) micUsers.add(name)
                        }
                    } finally {
                        try { root.recycle() } catch (_: Exception) {}
                    }
                }
                emptyCount = totalSlots - micUsers.size
            }
            else -> {
                totalSlots = 0; emptyCount = 0
            }
        }

        return mapOf(
            "mode" to when {
                isVoiceLive -> "voice_2x4"
                isChatroom -> "chatroom_3x3"
                else -> "normal"
            },
            "total_slots" to totalSlots,
            "occupied" to micUsers.size,
            "available" to emptyCount.coerceAtLeast(0),
            "users_on_mic" to micUsers
        )
    }
}
