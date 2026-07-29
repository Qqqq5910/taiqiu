package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.apps.douyin.DouyinPageDetector
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 关注当前抖音视频作者。
 *
 * 策略：直接通过 resource-id jg5 定位关注按钮（未关注状态下该节点存在，
 * 已关注或直播间则不存在，自动跳过）。
 * 筛选条件：屏幕内 + 右侧区域（cx > 60%）+ isClickable。
 */
class FollowAuthorTool : BaseTool() {

    companion object {
        private const val TAG = "FollowAuthor"

        fun follow(service: ClawAccessibilityService): Boolean {
            val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
            val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
            val screenRect = Rect(0, 0, screenW, screenH)
            val rightSideX = (screenW * 0.60).toInt()

            val nodes = service.findNodesById(DouyinResIds.FEED_FOLLOW_BTN_ID)
            try {
                for (node in nodes) {
                    val b = Rect(); node.getBoundsInScreen(b)

                    if (!Rect.intersects(b, screenRect)) continue
                    if (b.centerX() < rightSideX) continue
                    if (!node.isClickable) continue

                    // 有子节点 = 未关注（"+" 图标存在）；无子节点 = 已关注，跳过
                    val childCount = node.childCount
                    if (childCount == 0) {
                        Log.i(TAG, "[Follow] ${DouyinResIds.FEED_FOLLOW_BTN_ID} 无子节点，已关注，跳过")
                        continue
                    }

                    Log.i(TAG, "[Follow] ${DouyinResIds.FEED_FOLLOW_BTN_ID} found bounds=$b childCount=$childCount")

                    val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    Log.i(TAG, "[Follow] performAction(CLICK) ok=$ok")
                    if (ok) return true

                    // performAction 失败时坐标 tap 兜底
                    val tapX = b.centerX().coerceIn(0, screenW - 1)
                    val tapY = b.centerY().coerceIn(0, screenH - 1)
                    val tapOk = service.performTap(tapX, tapY)
                    Log.i(TAG, "[Follow] tap fallback ($tapX,$tapY) ok=$tapOk")
                    if (tapOk) return true
                }
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }

            Log.w(TAG, "[Follow] jg5 未找到（已关注 / 直播间 / 非视频页）")
            return false
        }
    }

    override fun getName() = "dy_follow_author"
    override fun getDisplayName() = "抖音-关注作者"

    override fun getDescriptionEN() =
        "Follows the author of the currently displayed Douyin video. " +
        "Directly locates the follow button by resource-id and performs ACTION_CLICK. " +
        "Skips gracefully if already following or in a live stream. No parameters needed."

    override fun getDescriptionCN() =
        "关注当前抖音视频的作者。\n" +
        "直接通过 resource-id 定位右侧「+」关注按钮并点击，已关注或直播间自动跳过。无需参数。"

    override fun getParameters(): List<ToolParameter> = listOf(
        ToolParameter("probability", "number", "触发概率 (0.0-1.0)，必填", true)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val probability = (params["probability"] as? Number)?.toDouble()
            ?: return ToolResult.error("缺少必填参数 probability")

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val roll = java.util.Random().nextDouble()
        if (roll >= probability) {
            Log.i(TAG, "[Follow] 随机值 $roll >= 目标概率 $probability，跳过操作")
            return ToolResult.success(mapOf(
                "action" to "skipped_by_probability",
                "roll" to String.format("%.2f", roll).toDouble(),
                "target" to probability
            ))
        }

        // 状态验证
        val currentPageStr = DouyinPageDetector.detect(service)
        val type = try { 
            DouyinPageDetector.PageType.valueOf(currentPageStr.uppercase()) 
        } catch(e: Exception) { 
            DouyinPageDetector.PageType.UNKNOWN 
        }
        val allowedPages = listOf(
            DouyinPageDetector.PageType.FEED_VIDEO, 
            DouyinPageDetector.PageType.FEED_AD,
            DouyinPageDetector.PageType.SEARCH_VIDEO
        )
        if (type !in allowedPages) {
            return ToolResult.error("当前页面 [${type.displayName}] 不支持关注作者。请确保处于：推荐·短视频、推荐·广告 或 搜索流·视频 页面。")
        }

        val screenSummary = service.getScreenSummary() ?: ""
        val followed = follow(service)
        return ToolResult.success(mapOf(
            "action"  to if (followed) "followed" else "already_followed",
            "summary" to screenSummary,
        ))
    }
}
