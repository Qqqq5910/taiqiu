package com.apk.claw.android.apps.douyin.tools

import android.util.Log
import com.apk.claw.android.apps.douyin.DouyinResIds
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.tool.BaseTool
import com.apk.claw.android.tool.ToolParameter
import com.apk.claw.android.tool.ToolResult

/**
 * 获取当前登录账号的个人主页数据。
 *
 * 执行步骤：
 *  1. 若当前不在「我」页面，先通过底部 Tab 导航过去
 *  2. 通过 Resource ID 直接读取昵称、抖音号、获赞、互关、关注、粉丝字段
 *  3. 以结构化文本返回（供 LLM 解析或直接转 JSON）
 *
 * Resource ID 映射（基于 UI dump 确认）：
 *   sga  → 昵称
 *   4bn  → 抖音号（含前缀「抖音号：」）
 *   4mi  → 获赞数
 *   4ml  → 互关数
 *   4mp  → 关注数
 *   4mb  → 粉丝数
 */
class GetMyProfileTool : BaseTool() {

    companion object {
        private const val TAG = "GetMyProfileTool"
        private const val READ_WAIT_MS = 500L
    }

    override fun getName()        = "dy_get_my_profile"
    override fun getDisplayName() = "抖音-获取我的主页信息"

    override fun getDescriptionEN() =
        "Navigate to the 'Me' (我) profile tab and extract the current account's profile data: " +
        "nickname, Douyin ID, likes received, mutual follows, following count, and followers count. " +
        "No parameters required. Returns structured data."

    override fun getDescriptionCN() =
        "导航到抖音「我」页面，提取当前登录账号的个人信息：" +
        "昵称、抖音号、获赞数、互关数、关注数、粉丝数。无需任何参数，返回结构化数据。"

    override fun getParameters(): List<ToolParameter> = emptyList()

    override fun execute(params: Map<String, Any>): ToolResult {
        val service = ClawAccessibilityService.getInstance()
            ?: return ToolResult.error("无障碍服务未运行")

        // Step 1: 导航到「我」页面
        val navResult = NavigateToTool().execute(mapOf("target" to "my_profile"))
        if (!navResult.isSuccess) return navResult

        Thread.sleep(READ_WAIT_MS)

        // Step 2: 读取各字段
        val nickname   = readTextById(service, DouyinResIds.PROFILE_NICKNAME_ID)
        val douyinRaw  = readTextById(service, DouyinResIds.PROFILE_DOUYIN_ID_TEXT_ID)
        val likes      = readTextById(service, DouyinResIds.MY_PROFILE_LIKES_ID)
        val mutual     = readTextById(service, DouyinResIds.MY_PROFILE_MUTUAL_ID)
        val following  = readTextById(service, DouyinResIds.MY_PROFILE_FOLLOWING_ID)
        val followers  = readTextById(service, DouyinResIds.MY_PROFILE_FOLLOWERS_ID)

        // 清理抖音号前缀（原始文本格式："抖音号：46103192969"）
        val douyinId = douyinRaw?.removePrefix("抖音号：")?.removePrefix("抖音号:")?.trim()

        Log.i(TAG, "profile => nickname=$nickname douyinId=$douyinId " +
                   "likes=$likes mutual=$mutual following=$following followers=$followers")

        if (nickname == null && douyinId == null) {
            return ToolResult.error("无法读取主页信息，请确认已在「我」页面且页面已完全加载")
        }

        return ToolResult.success(mapOf(
            "nickname"  to nickname,
            "douyin_id" to douyinId,
            "likes"     to likes,
            "mutual"    to mutual,
            "following" to following,
            "followers" to followers,
        ))
    }

    // ── 通用工具方法 ──────────────────────────────────────────────────────

    private fun readTextById(service: ClawAccessibilityService, resId: String): String? {
        val nodes = service.findNodesById(resId)
        return try {
            nodes.firstOrNull()?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        } finally {
            ClawAccessibilityService.recycleNodes(nodes)
        }
    }

}