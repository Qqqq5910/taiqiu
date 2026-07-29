package com.apk.claw.android.apps.douyin

import android.graphics.Rect
import android.util.Log
import com.apk.claw.android.core.PageDetector
import com.apk.claw.android.service.ClawAccessibilityService

/**
 * 抖音页面类型检测器。
 *
 * 通过分析无障碍树中的特征节点（resource-id / text / content-desc）
 * 配合 80% 屏幕重叠过滤，识别当前所处的抖音页面类型。
 *
 * 可被 agent 工具（GetCurrentPageTool）直接调用，
 * 也可在其他工具内部（BrowseFeedTool / GoToFeedTool 等）使用。
 */
object DouyinPageDetector : PageDetector {

    private const val TAG = "PageDetector"
    private const val DOUYIN_PKG = "com.ss.android.ugc.aweme"

    enum class PageType(val displayName: String, val description: String) {
        /** 推荐流：普通短视频 */
        FEED_VIDEO("推荐流-视频", "推荐流中的普通短视频"),
        /** 推荐流：广告内容 */
        FEED_AD("推荐流-广告", "推荐流中的广告内容"),
        /** 推荐流：直播预览卡片（还未进入直播间） */
        FEED_LIVE_PREVIEW("推荐流-直播预览", "推荐流中的直播卡片（点击可进入直播间）"),
        /** 推荐流：评论面板（从底部滑出的评论列表） */
        FEED_COMMENT_PANEL("推荐流-评论面板", "视频播放页点击评论弹出的评论面板"),
        /** 已进入直播间（全屏直播） */
        LIVE_ROOM("直播流-直播间", "已进入直播间，全屏展示直播内容"),
        /** 主播侧直播间 */
        ANCHOR_LIVE_ROOM("直播流-主播间", "主播侧的直播界面，包含直播控制按钮（如关闭、互动、更多等）"),
        /** 结束直播确认弹窗 */
        LIVE_CLOSE_CONFIRM("直播流-结束确认", "点击关闭直播后弹出的二次确认弹窗"),
        /** 主播侧连线管理页面 */
        ANCHOR_CONNECT_MANAGEMENT("直播流-连线管理", "主播侧管理观众连线、申请消息和邀请连线的页面"),
        /** 直播频道页：以卡片列表形式展示多个直播间 */
        LIVE_FEED_PREVIEW("直播流-预览", "抖音直播频道页，以卡片列表展示可进入的直播间"),
        /** 底部Tab「朋友」 */
        FRIENDS("朋友", "底部Tab「朋友」，展示关注者发布的视频动态"),
        /** 底部Tab「消息」 */
        MESSAGES("消息", "底部Tab「消息」，私信与通知消息列表"),
        /** 私信对话页：与某个用户的聊天界面 */
        CHAT_PAGE("消息-私信对话", "与特定博主/好友的私信聊天页面"),
        /** 底部Tab「我」：本账号个人主页 */
        MY_PROFILE("我", "底部Tab「我」，当前登录账号的个人主页"),
        /** 他人主页：点击头像进入的博主个人页面 */
        AUTHOR_PROFILE("博主主页", "点击博主头像进入的他人个人主页"),
        /** 搜索结果页 */
        SEARCH_RESULTS("搜索结果", "抖音搜索关键词后的结果列表页面"),
        /** 搜索流视频：从搜索结果点击进入的视频播放页 */
        SEARCH_VIDEO("搜索流-视频", "从搜索结果点击进入的视频播放页，顶部通常带有搜索框"),
        /** 无法识别 */
        UNKNOWN("未知页面", "无法识别的页面状态")
    }

    /**
     * 检测当前页面类型。彻底剥离对 resource-id 的依赖，改为纯语义特征识别。
     */
    override fun detect(service: ClawAccessibilityService): String {
        val result = com.apk.claw.android.core.UniversalPageHandler.extract(service, "auto")
        val nodes = (result["nodes"] as? List<*>)?.filterIsInstance<Map<String, Any>>() ?: emptyList()

        val allTexts = nodes.mapNotNull { it["text"] as? String }
        val allDescs = nodes.mapNotNull { it["desc"] as? String }

        // 1. 悬浮层或强制覆盖页 (优先判断，因为它们可能遮挡底层)
        val overlayType = when {
            ("综合" in allTexts && "视频" in allTexts && "用户" in allTexts) || 
            ("搜索" in allTexts && "扫一扫" in allDescs && "返回" in allDescs) -> PageType.SEARCH_RESULTS
            "发条评论，说说你的感受" in allTexts || "留下你的精彩评论" in allTexts || "放大评论区" in allDescs -> PageType.FEED_COMMENT_PANEL
            "发送，按钮" in allDescs || "发消息..." in allTexts || "按住 说话" in allTexts -> PageType.CHAT_PAGE
            "返回" in allDescs && "搜索" in allDescs && allDescs.any { it.contains("分享") } && allDescs.any { it.contains("评论") } -> PageType.SEARCH_VIDEO
            else -> null
        }
        
        if (overlayType != null) {
            Log.d(TAG, "→ ${overlayType.name}")
            return overlayType.name.lowercase()
        }

        // 2. 根据底部导航判定
        val hasBottomNav = "首页" in allTexts && "我" in allTexts
        Log.d(TAG, "hasBottomNav=$hasBottomNav")

        val mainType = if (hasBottomNav) {
            when {
                "已选中，推荐，按钮" in allDescs -> {
                    if ("点击进入直播间" in allTexts) PageType.FEED_LIVE_PREVIEW
                    else if ("广告" in allTexts) PageType.FEED_AD
                    else PageType.FEED_VIDEO
                }
                "互动消息" in allTexts || "新关注我的" in allTexts || "发现群聊" in allTexts || "更多面板" in allDescs || allDescs.any { it.contains("消息") && it.contains("已选中") } -> PageType.MESSAGES
                "编辑资料" in allTexts || "添加朋友" in allTexts -> PageType.MY_PROFILE
                "发日常" in allTexts -> PageType.FRIENDS
                "返回推荐页" in allTexts || "返回推荐页" in allDescs -> PageType.LIVE_FEED_PREVIEW
                else -> PageType.UNKNOWN
            }
        } else {
            // 无底部导航
            when {
                "获赞" in allTexts && ("粉丝" in allTexts || "关注" in allTexts) -> PageType.AUTHOR_PROFILE
                "说点什么..." in allTexts || "说点什么..." in allDescs || "礼物" in allDescs || "加入粉丝团" in allDescs -> PageType.LIVE_ROOM
                ("连线" in allTexts || "连房间" in allTexts) && "互动" in allTexts -> PageType.ANCHOR_LIVE_ROOM
                "申请消息" in allTexts && "邀请连线" in allTexts -> PageType.ANCHOR_CONNECT_MANAGEMENT
                "确定结束直播?" in allTexts -> PageType.LIVE_CLOSE_CONFIRM
                else -> PageType.UNKNOWN
            }
        }

        Log.d(TAG, "→ ${mainType.name}")
        return mainType.name.lowercase()
    }

    override fun getDisplayName(pageType: String): String {
        return try {
            PageType.valueOf(pageType.uppercase()).displayName
        } catch (e: Exception) {
            pageType
        }
    }
}
