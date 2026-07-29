package com.apk.claw.android.apps.douyin.tools

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult
import java.util.Random

/**
 * 对当前抖音视频执行收藏/取消收藏操作。
 *
 * 参数：
 *   probability (必填, 0.0-1.0)：触发概率。只有当内部随机值 >= 该概率时才执行。
 */
class FavoriteVideoTool : BaseTool() {

    companion object {
        private const val TAG = "FavoriteVideo"

        fun favorite(service: ClawAccessibilityService): Boolean {
            val screenW = service.getScreenWidth().takeIf { it > 0 } ?: 1080
            val screenH = service.getScreenHeight().takeIf { it > 0 } ?: 2400
            val screenRect = Rect(0, 0, screenW, screenH)
            val rightSideX = (screenW * 0.60).toInt()

            val nodes = service.findNodesById(DouyinResIds.FEED_FAVORITE_BTN_ID)
            try {
                val node = nodes.find { n ->
                    val b = Rect(); n.getBoundsInScreen(b)
                    Rect.intersects(b, screenRect) && b.centerX() > rightSideX
                }

                if (node == null) {
                    Log.w(TAG, "[Favorite] 未找到可见的收藏按钮")
                    return false
                }

                val b = Rect(); node.getBoundsInScreen(b)
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (ok) return true

                return service.performTap(b.centerX(), b.centerY())
            } finally {
                ClawAccessibilityService.recycleNodes(nodes)
            }
        }
    }

    override fun getName() = "dy_favorite_video"
    override fun getDisplayName() = "抖音-收藏视频"

    override fun getDescriptionEN() =
        "Favorites or unfavorites the current video based on a probability parameter. " +
        "Parameters: probability (number, 0.0-1.0, required)."

    override fun getDescriptionCN() =
        "根据概率对当前视频执行收藏或取消收藏操作。\n" +
        "参数：probability (数字, 0.0-1.0, 必填)。只有内部随机值 >= 该概率时才会触发点击。"

    override fun getParameters() = listOf(
        ToolParameter("probability", "number", "触发概率 (0.0-1.0)，必填", true)
    )

    override fun execute(params: Map<String, Any>): ToolResult {
        val probability = (params["probability"] as? Number)?.toDouble()
            ?: return ToolResult.error("缺少必填参数 probability")

        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        val roll = Random().nextDouble()
        if (roll >= probability) {
            Log.i(TAG, "[Favorite] 随机值 $roll >= 目标概率 $probability，跳过操作")
            return ToolResult.success(mapOf(
                "action" to "skipped_by_probability",
                "roll" to String.format("%.2f", roll).toDouble(),
                "target" to probability
            ))
        }

        Log.i(TAG, "[Favorite] 随机值 $roll < 目标概率 $probability，执行收藏")
        val success = favorite(service)
        return if (success) {
            ToolResult.success(mapOf("action" to "favorited", "roll" to roll))
        } else {
            ToolResult.error("收藏失败：未找到按钮或点击无效")
        }
    }
}
