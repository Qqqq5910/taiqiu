package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.log.CallTracer
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import com.apk.claw.android.apps.douyin.utils.DouyinUiUtils

/**
 * 关注直播间麦上用户工具（dy_follow_mic_users）。
 *
 * 流程：
 *   1. 校验当前页面是否处于直播间（LIVE_ROOM）。
 *   2. 扫描屏幕并过滤、定位出所有上麦用户的麦位（通过“主播昵称  ”前缀或“主持”判断）。
 *   3. 对这些麦位根据 Y 轴和 X 轴坐标进行网格化排序，去重。
 *   4. 根据 max_count 限制和随机概率概率进行降序或乱序。
 *   5. 循环点击每个麦位，弹出资料面板，检测并执行关注（若已关注则跳过），关闭面板，循环处理下一个。
 */
class FollowMicUsersTool : BaseTool() {

    companion object {
        private const val TAG = "FollowMicUsers"
    }

    private data class MicSeat(
        val name: String,
        val bounds: Rect
    )

    override fun getName() = "dy_follow_mic_users"
    override fun getDisplayName() = "抖音-关注麦上用户"

    override fun getDescriptionEN() =
        "Identifies and follows users currently on the microphone seats in a live room. " +
        "Allows limiting the maximum follow count and randomizing the order of operations based on probability."

    override fun getDescriptionCN() =
        "自动定位直播间麦上的所有上麦用户并进行批量关注。支持设置最大关注上限，以及是否通过随机概率打乱关注的顺序。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter(
            "max_count", "integer",
            "最多关注的用户数量，默认为 -1。-1 表示关注当前麦上的所有人；正数表示设置的上限值。",
            false
        ),
        ToolParameter(
            "random_order_probability", "number",
            "使用随机顺序点击关注的概率 (0.0-1.0)，默认 0.0（即完全按顺序 [1至9号麦] 关注）。",
            false
        )
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        // 1. 校验当前页面状态是否属于直播间
        val currentPageStr = DouyinPageDetector.detect(service)
        val pageType = try {
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase())
        } catch (e: Exception) {
            DouyinPageDetector.PageType.UNKNOWN
        }

        if (pageType != DouyinPageDetector.PageType.LIVE_ROOM) {
            return ToolResult.error("当前页面 [${pageType.displayName}] 不是直播间，请先确保进入了直播间后再执行关注麦上用户。")
        }

        val maxCount = optionalInt(params, "max_count", -1)
        val randomOrderProb = params["random_order_probability"]?.toString()?.toDoubleOrNull() ?: 0.0

        val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
        val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
        val screenRect = Rect(0, 0, screenW, screenH)

        // 2. 严格检测是否为聊天室 9 宫格模式
        val isChatroom = DouyinUiUtils.isChatroomMode(service, screenW, screenH)
        if (!isChatroom) {
            Log.i(TAG, "未检测到聊天室 9 宫格模式，返回报错")
            return ToolResult.error("当前仅支持聊天室 9 宫格模式，其他模式（如 PK 模式）正在开发中，敬请期待。")
        }

        // 2.5 检查本账号是否在麦上（连线中）
        val connectionStatus = readConnectionStatus(service, screenRect)
        if (connectionStatus == "连线中") {
            Log.i(TAG, "检测到本账号正在连线中，返回报错")
            return ToolResult.error("检测到您当前正在麦上（连线中），暂不支持在连线状态下执行批量关注操作。请先下麦或断开连线后再重试。")
        }

        Log.i(TAG, "检测到聊天室 9 宫格模式，开始收集麦位")

        // 3. 收集麦位（仅使用聊天室逻辑）
        val rawSeats = collectChatroomSeats(service, screenW, screenH)

        if (rawSeats.isEmpty()) {
            Log.i(TAG, "未在当前屏幕上发现任何麦上用户节点")
            return ToolResult.success(mapOf(
                "action" to "no_users_found",
                "message" to "在直播间屏幕上没有识别出麦位上的主播昵称或主持字样"
            ))
        }

        // 4. 排序与截断处理
        val roll = java.util.Random().nextDouble()
        val randomOrder = roll < randomOrderProb
        val orderedSeats = if (randomOrder) rawSeats.shuffled() else rawSeats
        val finalSeats = if (maxCount > 0) orderedSeats.take(maxCount) else orderedSeats

        Log.i(TAG, "已找到 ${rawSeats.size} 个麦位，排序后: ${rawSeats.map { it.name }}，执行数量: ${finalSeats.size}，是否随机打乱: $randomOrder")
        CallTracer.recordSub("follow_mic_users.start", System.currentTimeMillis(), mapOf(
            "total_found" to rawSeats.size,
            "ordered_names" to rawSeats.map { it.name },
            "random_order" to randomOrder,
            "max_count" to maxCount,
            "mode" to "chatroom"
        ))

        var processedCount = 0
        var followedCount = 0
        var skippedCount = 0
        val details = ArrayList<Map<String, Any>>()

        // 6. 循环执行点击 and 关注
        for (seat in finalSeats) {
            Log.i(TAG, "开始处理麦位用户 [${seat.name}], Bounds: ${seat.bounds.toShortString()}")
            val tapOk = service.performTap(seat.bounds.centerX(), seat.bounds.centerY())
            if (!tapOk) {
                Log.w(TAG, "点击麦位 [${seat.name}] 失败，跳过")
                details.add(mapOf("name" to seat.name, "status" to "failed_click_seat"))
                continue
            }

            // 等待弹窗加载动画完成
            var popupFound = false
            for (i in 0 until 10) {
                val testNodes = service.findNodesById(DouyinResIds.LIVE_ROOM_POPUP_FOLLOW_TEXT_ID)
                if (testNodes.isNotEmpty()) {
                    popupFound = true
                    ClawAccessibilityService.recycleNodes(testNodes)
                    break
                }
                ClawAccessibilityService.recycleNodes(testNodes)
                Thread.sleep(300)
            }

            if (!popupFound) {
                Log.w(TAG, "等待资料面板超时 [${seat.name}]")
                details.add(mapOf("name" to seat.name, "status" to "popup_timeout"))
                continue
            }

            // 查找资料卡片上的按钮状态
            var isAlreadyFollowed = false
            var followButton: AccessibilityNodeInfo? = null

            // 1. 先尝试通过 ID 查找所有可能包含文本的节点
            val potentialNodes = service.findNodesById(DouyinResIds.LIVE_ROOM_POPUP_FOLLOW_TEXT_ID)
            for (node in potentialNodes) {
                val text = node.text?.toString() ?: ""
                if (text == "取关" || text == "已关注" || text == "鍙栧叧") {
                    isAlreadyFollowed = true
                    break
                }
                if (text == "关注" || text == "鍏虫敞") {
                    followButton = node
                }
            }
            ClawAccessibilityService.recycleNodes(potentialNodes)

            // 2. 如果没找到关注按钮，尝试通过描述信息查找（针对 9 宫格新版 UI）
            if (!isAlreadyFollowed && followButton == null) {
                val root = service.rootWithPrefetch
                if (root != null) {
                    try {
                        service.traverseScreenDFS(root, Rect(0, 0, screenW, screenH), 0) { node, _, _ ->
                            val desc = node.contentDescription?.toString() ?: ""
                            val text = node.text?.toString() ?: ""
                            
                            // 检查描述信息
                            if (desc == "关注 按钮" || desc == "已关注 按钮" || desc == "取消关注 按钮" || desc == "取关 按钮") {
                                if (desc.contains("已关注") || desc.contains("取消关注") || desc.contains("取关")) {
                                    isAlreadyFollowed = true
                                } else {
                                    followButton = node
                                }
                                return@traverseScreenDFS false
                            }
                            
                            // 检查文本信息
                            if (text == "关注" || text == "已关注" || text == "取消关注" || text == "取关") {
                                if (text != "关注") {
                                    isAlreadyFollowed = true
                                } else {
                                    followButton = node
                                }
                                return@traverseScreenDFS false
                            }
                            true
                        }
                    } finally {
                        try { root.recycle() } catch (e: Exception) {}
                    }
                }
            }

            var status = "skipped_already_followed"
            if (isAlreadyFollowed) {
                Log.i(TAG, "用户 [${seat.name}] 已是关注状态，直接跳过")
                skippedCount++
            } else {
                if (followButton != null) {
                    val btnRect = Rect()
                    followButton.getBoundsInScreen(btnRect)
                    val clickBtnOk = service.performTap(btnRect.centerX(), btnRect.centerY())
                    if (clickBtnOk) {
                        Log.i(TAG, "成功点击关注用户 [${seat.name}]")
                        followedCount++
                        status = "followed_success"
                    } else {
                        Log.w(TAG, "点击关注按钮失败 [${seat.name}]")
                        status = "failed_click_follow"
                    }
                    Thread.sleep(1000) // 等待接口回执
                } else {
                    Log.w(TAG, "未在用户 [${seat.name}] 资料面板上找到关注按钮")
                    status = "follow_button_not_found"
                }
            }

            details.add(mapOf("name" to seat.name, "status" to status))
            processedCount++

            // 点击背景上半区域关闭资料卡片，返回直播间
            val closeX = screenW / 2
            val closeY = screenH / 4
            service.performTap(closeX, closeY)
            Thread.sleep(1000) // 等待关闭动画
        }

        CallTracer.recordSub("follow_mic_users.complete", System.currentTimeMillis(), mapOf(
            "total_processed" to processedCount,
            "followed_count" to followedCount,
            "skipped_count" to skippedCount,
            "mode" to "chatroom"
        ))

        return ToolResult.success(mapOf(
            "action" to "completed",
            "total_processed" to processedCount,
            "followed_count" to followedCount,
            "skipped_count" to skippedCount,
            "details" to details
        ))
    }

    private fun collectChatroomSeats(service: ClawAccessibilityService, screenW: Int, screenH: Int): List<MicSeat> {
        val finalSlots = DouyinUiUtils.getChatroomMicSlots(service, screenW, screenH)
        val seats = mutableListOf<MicSeat>()
        val finalRoot = service.rootWithPrefetch ?: return emptyList()
        try {
            for (slot in finalSlots) {
                var occupantName = ""
                service.traverseScreenDFS(finalRoot, Rect(0, 0, screenW, screenH), 0) { node, bounds, _ ->
                    if (slot.contains(bounds)) {
                        val text = (node.text ?: node.contentDescription)?.toString() ?: ""
                        if (text.isNotEmpty() && text.length < 20 &&
                            text != "主持" && !text.contains("榜") && !text.contains("按钮")) {
                            occupantName = text
                            return@traverseScreenDFS false
                        }
                    }
                    true
                }
                if (occupantName.isNotEmpty()) {
                    seats.add(MicSeat(occupantName, slot))
                }
            }
        } finally {
            try { finalRoot.recycle() } catch (e: Exception) {}
        }
        return seats
    }

    private fun readConnectionStatus(service: ClawAccessibilityService, screenRect: Rect): String {
        val nodes = service.findNodesById(DouyinResIds.LIVE_ROOM_CONNECTION_BTN_ID)
        return try {
            val visible = nodes.filter { node ->
                val b = Rect()
                node.getBoundsInScreen(b)
                Rect.intersects(b, screenRect) && b.width() > 0
            }
            if (visible.isEmpty()) return "未知"

            val node = visible.first()
            val desc = node.contentDescription?.toString() ?: ""
            if (desc.contains("连线中")) "连线中" else "未连线"
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }
}
