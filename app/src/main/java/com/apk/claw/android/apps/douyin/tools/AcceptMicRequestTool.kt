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

class AcceptMicRequestTool : BaseTool() {

    companion object {
        private const val TAG = "AcceptMicRequest"
        private const val MAX_SCROLL_ROUNDS = 20
    }

    override fun getName() = "dy_accept_mic_request"
    override fun getDisplayName() = "抖音-接受连线申请"

    override fun getDescriptionCN() =
        "在主播直播间接受指定用户的连线申请，或接受所有申请直到麦位满。"

    override fun getDescriptionEN() =
        "Accept a specific user's mic request in the anchor live room, or accept all pending requests until mic slots are full."

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "username", "string",
            "要接受上麦的用户昵称。accept_all=false 时必须提供。",
            false
        ),
        ToolParameter(
            "accept_all", "boolean",
            "是否接受所有申请。为 true 时忽略 username，按顺序接受直到麦位满。默认 false。",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400

        val username = optionalString(params, "username", "")
        val acceptAll = params["accept_all"]?.toString()?.toBoolean() ?: false

        if (!acceptAll && username.isBlank()) {
            return ToolResult.error("必须指定 username 或设置 accept_all=true")
        }

        // Step 1: 确保在主播直播间
        var page = DouyinPageDetector.detect(service)
        if (page == "anchor_connect_management") {
            service.pressBack()
            Thread.sleep(800)
            page = DouyinPageDetector.detect(service)
        }
        if (page != "anchor_live_room") {
            return ToolResult.error("当前不在主播直播间，请先开播或返回直播间")
        }

        // Step 2: 读取麦位状态
        val micStatus = collectMicStatus(service, screenW, screenH)
        val available = (micStatus["available"] as? Int) ?: 0
        if (available <= 0) {
            val totalSlots = (micStatus["total_slots"] as? Int) ?: 0
            val micUsers = (micStatus["users_on_mic"] as? List<*>)?.joinToString("、") ?: ""
            return ToolResult.error(
                "${totalSlots}个麦位全部在麦，无空闲。当前麦上：${micUsers}。请先管理麦位再接受新用户。"
            )
        }

        // Step 3: 打开连线管理面板 + 切换Tab + 刷新
        if (!DouyinUiUtils.openConnectPanel(service, screenW, screenH)) {
            return ToolResult.error("打开连线管理面板失败")
        }
        if (!DouyinUiUtils.switchToApplyTab(service, screenW, screenH)) {
            DouyinUiUtils.closeConnectPanel(service)
            return ToolResult.error("切换到申请消息Tab失败")
        }
        DouyinUiUtils.pullToRefresh(service, screenW, screenH)

        return if (acceptAll) {
            executeAcceptAll(service, screenW, screenH, available)
        } else {
            executeAcceptSingle(service, screenW, screenH, username)
        }
    }

    private fun executeAcceptSingle(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
        username: String
    ): ToolResult {
        val allNames = mutableListOf<String>()

        for (round in 0 until MAX_SCROLL_ROUNDS) {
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
                    val rid = child.viewIdResourceName ?: ""
                    if (rid.endsWith("s=q") || rid.endsWith("2no")) continue

                    val nameNode = DouyinUiUtils.findDescendantById(child, "tv_name")
                    val name = nameNode?.text?.toString() ?: continue
                    if (name.isEmpty()) continue
                    if (!allNames.contains(name)) allNames.add(name)

                    if (name == username) {
                        val acceptNode = DouyinUiUtils.findDescendantById(child, "th=")
                        if (acceptNode == null) {
                            Log.w(TAG, "找到用户'$username'但未找到接受按钮")
                            continue
                        }
                        val btnRect = Rect()
                        acceptNode.getBoundsInScreen(btnRect)

                        service.performTap(btnRect.centerX(), btnRect.centerY())
                        Log.i(TAG, "点击接受按钮: $username bounds=${btnRect.toShortString()}")

                        Thread.sleep(1500)
                        DouyinUiUtils.closeConnectPanel(service)
                        return ToolResult.success(mapOf(
                            "action" to "accepted",
                            "username" to username,
                            "message" to "已接受'${username}'上麦"
                        ))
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
                Log.d(TAG, "round=$round 到底，未找到目标用户")
                break
            }

            scrollListUp(service, screenW, screenH)
            Thread.sleep(800)
        }

        DouyinUiUtils.closeConnectPanel(service)
        return ToolResult.error(
            "未找到用户'$username'，当前申请列表：${allNames.joinToString("、")}。请检查用户名是否正确。"
        )
    }

    private fun executeAcceptAll(
        service: ClawAccessibilityService,
        screenW: Int,
        screenH: Int,
        maxAccept: Int
    ): ToolResult {
        val acceptedList = mutableListOf<String>()
        var acceptedCount = 0
        val seenNames = mutableSetOf<String>()
        var hasMoreInList = false

        for (round in 0 until MAX_SCROLL_ROUNDS) {
            if (acceptedCount >= maxAccept) {
                hasMoreInList = true
                break
            }

            val recyclerNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_LIST_ID)
            try {
                val recycler = recyclerNodes.firstOrNull()
                if (recycler == null) {
                    Log.w(TAG, "round=$round RecyclerView 未找到")
                    break
                }

                val childCount = recycler.childCount
                for (i in 0 until childCount) {
                    if (acceptedCount >= maxAccept) {
                        hasMoreInList = true
                        break
                    }

                    val child = recycler.getChild(i) ?: continue
                    val rid = child.viewIdResourceName ?: ""
                    if (rid.endsWith("s=q") || rid.endsWith("2no")) continue

                    val nameNode = DouyinUiUtils.findDescendantById(child, "tv_name")
                    val name = nameNode?.text?.toString() ?: continue
                    if (name.isEmpty() || !seenNames.add(name)) continue

                    val acceptNode = DouyinUiUtils.findDescendantById(child, "th=")
                    if (acceptNode == null) continue
                    val btnRect = Rect()
                    acceptNode.getBoundsInScreen(btnRect)

                    service.performTap(btnRect.centerX(), btnRect.centerY())
                    Log.i(TAG, "accept_all: 接受 $name bounds=${btnRect.toShortString()}")
                    acceptedList.add(name)
                    acceptedCount++
                    Thread.sleep(1500)
                }
            } finally {
                ClawAccessibilityService.recycleNodes(recyclerNodes)
            }

            if (acceptedCount >= maxAccept) break

            val hintNodes = service.findNodesById(DouyinResIds.CONNECT_PANEL_BOTTOM_HINT_ID)
            val reachedBottom = hintNodes.isNotEmpty()
            ClawAccessibilityService.recycleNodes(hintNodes)
            if (reachedBottom) {
                Log.d(TAG, "round=$round 到底")
                break
            }

            scrollListUp(service, screenW, screenH)
            Thread.sleep(800)
        }

        DouyinUiUtils.closeConnectPanel(service)

        return if (acceptedCount >= maxAccept && hasMoreInList) {
            ToolResult.success(mapOf(
                "action" to "partial_accept",
                "accepted" to acceptedList,
                "accepted_count" to acceptedCount,
                "message" to "已接受${acceptedCount}人，因麦位已满停止。"
            ))
        } else {
            ToolResult.success(mapOf(
                "action" to "accept_all_done",
                "accepted" to acceptedList,
                "accepted_count" to acceptedCount,
                "message" to "已接受全部${acceptedCount}个申请"
            ))
        }
    }

    private fun scrollListUp(service: ClawAccessibilityService, screenW: Int, screenH: Int) {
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
            service.performSwipe(midX, startY, midX, endY, 400)
        } finally {
            ClawAccessibilityService.recycleNodes(listNodes)
        }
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
