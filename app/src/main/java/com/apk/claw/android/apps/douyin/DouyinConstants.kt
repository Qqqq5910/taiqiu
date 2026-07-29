package com.apk.claw.android.apps.douyin

/**
 * 抖音 App 内常用的资源 ID 常量。
 */
object DouyinResIds {

    // ── 底部首页，然后顶部导航相关的id ──────────────────────────

    /** 直播频道页右上角的「返回推荐页」按钮 */
    const val LIVE_FEED_RETURN_ID = "com.ss.android.ugc.aweme:id/429"

    /** 直播频道 Tab 节点（用于判断当前激活状态） */
    const val LIVE_FEED_TAB_ID = "com.ss.android.ugc.aweme:id/3u5"

    // ── 当前所有page，包含推荐流，直播间，朋友，消息，我 都看了 ──────────────────────────
    /** 当前其他所有page ViewPager 容器 (用于提取摘要) */
    const val FEED_VIEWPAGER_ID = "com.ss.android.ugc.aweme:id/viewpager"


    // ── 推荐流 / 视频播放页 ──────────────────────────────────────────────

    /** 视频播放进度条 SeekBar（text=当前进度值，满量程=10000，仅视频时长 >30s 时出现） */
    const val FEED_PROGRESS_BAR_ID = "com.ss.android.ugc.aweme:id/4xg"

    /** 博主头像（视频右侧互动栏） */
    const val FEED_AVATAR_ID = "com.ss.android.ugc.aweme:id/user_avatar"

    /** 视频播放页的关注按钮 */
    const val FEED_FOLLOW_BTN_ID = "com.ss.android.ugc.aweme:id/jg5"

    /** 视频播放页的评论按钮外层容器（含 content-desc "评论N，按钮"，用于读取评论数） */
    const val FEED_COMMENT_OUTER_ID = "com.ss.android.ugc.aweme:id/ehm"

    /** 视频播放页的评论按钮内层可点击容器（用于点击打开评论面板） */
    const val FEED_COMMENT_BTN_ID = "com.ss.android.ugc.aweme:id/comment_container"

    /** 评论面板中的评论内容文本 */
    const val COMMENT_CONTENT_ID = "com.ss.android.ugc.aweme:id/content"

    /** 视频播放页的收藏按钮 */
    const val FEED_FAVORITE_BTN_ID = "com.ss.android.ugc.aweme:id/d9n"
    
    /** 推荐流卡片模式（网格列表）的 RecyclerView ID，用于检测是否处于卡片模式 */
    const val FEED_CARD_RECYCLER_ID = "com.ss.android.ugc.aweme:id/c1f"

    /** 视频播放页的点赞按钮 */
    const val FEED_LIKE_BTN_ID = "com.ss.android.ugc.aweme:id/f94"

    // ── 推荐流变体 二级类型 (FEED AD / LIVE PREVIEW) ──────────────────────────────

    /** 推荐流广告的 CTA 容器（立即购买等） */
    const val FEED_AD_CTA_CONTAINER_ID = "com.ss.android.ugc.aweme:id/r7m"

    /** 推荐流广告的 CTA 文字 */
    const val FEED_AD_CTA_TEXT_ID = "com.ss.android.ugc.aweme:id/p6d"

    /** 推荐流广告播放完毕后的「查看详情」按钮 */
    const val FEED_AD_DETAIL_BTN_ID = "com.ss.android.ugc.aweme:id/ihg"

    /** 推荐流广告播放完毕后的「重播」按钮 */
    const val FEED_AD_REPLAY_BTN_ID = "com.ss.android.ugc.aweme:id/ihk"

    /** 推荐流直播预览卡片的特征 ID (通常 desc 为"直播间") */
    const val FEED_LIVE_PREVIEW_CARD_ID = "com.ss.android.ugc.aweme:id/p=z"

    /** 推荐流直播预览卡片上的「点击进入直播间」提示 */
    const val FEED_LIVE_PREVIEW_TEXT_ID = "com.ss.android.ugc.aweme:id/sjp"

    // ── 直播间 (LIVE_ROOM) ──────────────────────────────────────────────

    /** 直播间底部的评论输入框入口 */
    const val LIVE_ROOM_CHAT_INPUT_ID = "com.ss.android.ugc.aweme:id/his"

    /** 直播间点击评论后弹出的键盘上方输入框 */
    const val LIVE_ROOM_POPUP_INPUT_ID = "com.ss.android.ugc.aweme:id/hlc"

    /** 直播间右下角的「小心心」（点赞） */
    const val LIVE_ROOM_LIKE_ID = "com.ss.android.ugc.aweme:id/ie3"

    /** 直播间顶部的关注按钮 */
    const val LIVE_ROOM_FOLLOW_BTN_ID = "com.ss.android.ugc.aweme:id/jjr"

    /** 直播间底部的连线状态/申请连线按钮 */
    const val LIVE_ROOM_CONNECTION_BTN_ID = "com.ss.android.ugc.aweme:id/1is"

    /** 直播间麦位/博主弹窗半屏卡片上 “关注” / “取关” 按钮的文本节点 ID */
    const val LIVE_ROOM_POPUP_FOLLOW_TEXT_ID = "com.ss.android.ugc.aweme:id/sb0"

    // ── 账号个人主页 (MY_PROFILE) ──────────────────────────────────────────

    /** 博主主页的「编辑资料」或「主页设置」按钮（本账号主页特征） */
    const val PROFILE_EDIT_BTN_ID = "com.ss.android.ugc.aweme:id/u5w"

    /** 我的主页 — 获赞数 */
    const val MY_PROFILE_LIKES_ID = "com.ss.android.ugc.aweme:id/4mi"

    /** 我的主页 — 互关数 */
    const val MY_PROFILE_MUTUAL_ID = "com.ss.android.ugc.aweme:id/4ml"

    /** 我的主页 — 关注数 */
    const val MY_PROFILE_FOLLOWING_ID = "com.ss.android.ugc.aweme:id/4mp"

    /** 我的主页 — 粉丝数 */
    const val MY_PROFILE_FOLLOWERS_ID = "com.ss.android.ugc.aweme:id/4mb"

    /** 博主主页侧边栏的「切换账号」按钮 */
    const val PROFILE_SWITCH_ACCOUNT_ID = "com.ss.android.ugc.aweme:id/nxt"

    /** 博主主页展示抖音号的文字节点 */
    const val PROFILE_DOUYIN_ID_TEXT_ID = "com.ss.android.ugc.aweme:id/4bn"

    // ── 其他博主主页 (PROFILE) ──────────────────────────────────────────

    /** 其他博主博主主页的关注按钮 */
    const val PROFILE_FOLLOW_BTN_ID = "com.ss.android.ugc.aweme:id/u5x"

    /** 博主主页的「私信」按钮 */
    const val PROFILE_DM_BTN_ID = "com.ss.android.ugc.aweme:id/x4i"

    /** 博主主页的博主昵称 TextView */
    const val PROFILE_NICKNAME_ID = "com.ss.android.ugc.aweme:id/sga"

    /** 博主主页的可滑动布局容器 (用于提取摘要) */
    const val AUTHOR_PROFILE_SCROLL_LAYOUT_ID = "com.ss.android.ugc.aweme:id/scroll_layout"

    /** 博主主页 — 获赞数 */
    const val AUTHOR_PROFILE_LIKES_ID = "com.ss.android.ugc.aweme:id/4mi"

    /** 博主主页 — 关注数 (Following) */
    const val AUTHOR_PROFILE_FOLLOWING_ID = "com.ss.android.ugc.aweme:id/4ml"

    /** 博主主页 — 粉丝数 (Followers) */
    const val AUTHOR_PROFILE_FOLLOWERS_ID = "com.ss.android.ugc.aweme:id/4mp"

    /** 博主主页 — 作品卡片容器 */
    const val AUTHOR_PROFILE_WORK_ITEM_ID = "com.ss.android.ugc.aweme:id/container"

    /** 博主主页 — 作品卡片点击区域 */
    const val AUTHOR_PROFILE_WORK_CLICK_ID = "com.ss.android.ugc.aweme:id/p=z"

    /** 博主主页 — 作品卡片上的点赞/播放文字 */
    const val AUTHOR_PROFILE_WORK_LABEL_ID = "com.ss.android.ugc.aweme:id/2=e"

    // ── 消息页面 (MESSAGES) ───────────────────────────────────────────

    /** 消息列表中每一项会话的容器 ID */
    const val MESSAGES_SESSION_ITEM_ID = "com.ss.android.ugc.aweme:id/ehu"

    // ── 朋友页面 (FRIENDS) ───────────────────────────────────────────

    /** 朋友页面顶部的「添加朋友」按钮 */
    const val FRIENDS_ADD_FRIEND_ID = "com.ss.android.ugc.aweme:id/h+_"

    /** 朋友页面视频下方的「私信」按钮 */
    const val FRIENDS_DM_BTN_ID = "com.ss.android.ugc.aweme:id/yau"

    /** 朋友页面顶部的「发日常」入口 */
    const val FRIENDS_POST_DAILY_ID = "com.ss.android.ugc.aweme:id/ibq"

    // ── 私信对话页 ──────────────────────────────────────────────────

    /** 私信对话页底部的消息输入框 (EditText) */
    const val CHAT_INPUT_ID = "com.ss.android.ugc.aweme:id/msg_et"

    /** 私信对话页输入文字后出现的「发送」按钮 */
    const val CHAT_SEND_BTN_ID = "com.ss.android.ugc.aweme:id/jde"

    /** 私信对话页顶部的对方昵称 */
    const val CHAT_TITLE_NICKNAME_ID = "com.ss.android.ugc.aweme:id/v02"

    // ── 评论区面板 ──────────────────────────────────────────────────

    /**  推荐流 / 视频播放页 -- 评论面板的输入框 (EditText) */
    const val COMMENT_INPUT_ID = "com.ss.android.ugc.aweme:id/ead"

    /** 推荐流 / 视频播放页 -- 评论面板的「发送」按钮 */
    const val COMMENT_SEND_BTN_ID = "com.ss.android.ugc.aweme:id/eej"

    // ── 搜索页面 ──────────────────────────────────────────────────

    /** 首页右上角的搜索入口按钮 */
    const val SEARCH_ENTRY_ID = "com.ss.android.ugc.aweme:id/094"

    /** 搜索框 EditText ID */
    const val SEARCH_INPUT_ID = "com.ss.android.ugc.aweme:id/et_search_kw"

    /** 搜索结果列表 (RecyclerView) ID */
    const val SEARCH_RESULT_LIST_ID = "com.ss.android.ugc.aweme:id/cj"

    /** 通用返回按钮 ID (常见于搜索页、二级页面) */
    const val BACK_BTN_ID = "com.ss.android.ugc.aweme:id/back_btn"

    // ── 发布流程 ──────────────────────────────────────────────────

    /** 首页底部的「+」发布按钮 */
    const val PUBLISH_PLUS_BTN_ID = "com.ss.android.ugc.aweme:id/z6-"

    /** 发布页面的「视频」Tab */
    const val PUBLISH_VIDEO_TAB_ID = "com.ss.android.ugc.aweme:id/2a7"

    /** 发布页面的「相册」按钮 */
    const val PUBLISH_ALBUM_BTN_ID = "com.ss.android.ugc.aweme:id/cox"

    /** 相册页面的「所有照片」下拉入口 */
    const val ALBUM_SELECTOR_ID = "com.ss.android.ugc.aweme:id/ddb"

    /** 相册列表中的第一个视频选择框 (兜底 ID) */
    const val ALBUM_ITEM_CHECKBOX_ID = "com.ss.android.ugc.aweme:id/loe"

    /** 相册页面的「下一步」按钮 */
    const val ALBUM_NEXT_BTN_ID = "com.ss.android.ugc.aweme:id/zv4"

    /** 视频编辑页面的「下一步」按钮 */
    const val EDIT_NEXT_BTN_ID = "com.ss.android.ugc.aweme:id/sf4"

    /** 发布配置页面的描述输入框 */
    const val PUBLISH_DESC_INPUT_ID = "com.ss.android.ugc.aweme:id/hmv"

    /** 输入描述后的「完成」按钮 */
    const val PUBLISH_DESC_DONE_ID = "com.ss.android.ugc.aweme:id/c4x"

    /** 发布配置页面的可见范围设置入口 */
    const val PUBLISH_VISIBILITY_ENTRY_ID = "com.ss.android.ugc.aweme:id/uzh"

    /** 发布配置页面的最终「发布」按钮 */
    const val PUBLISH_FINAL_BTN_ID = "com.ss.android.ugc.aweme:id/t=w"

    /** 退出发布流程时的「不保存返回」按钮 */
    const val PUBLISH_EXIT_DISCARD_ID = "com.ss.android.ugc.aweme:id/jqf"

    // ── 开直播流程 ──────────────────────────────────────────────────

    /** 开直播设置页：可见范围入口容器 */
    const val LIVE_START_VISIBILITY_ENTRY_ID = "com.ss.android.ugc.aweme:id/a82"

    /** 可见范围选择页：所有人可见按钮 */
    const val LIVE_VISIBILITY_PUBLIC_BTN_ID = "com.ss.android.ugc.aweme:id/e3s"

    /** 可见范围选择页：试播彩排按钮 */
    const val LIVE_VISIBILITY_TEST_BTN_ID = "com.ss.android.ugc.aweme:id/e3u"

    /** 试播可见范围确认页：完成按钮 */
    const val LIVE_VISIBILITY_DONE_BTN_ID = "com.ss.android.ugc.aweme:id/y=o"

    /** 开直播设置页：多人连线/聊天室开关 (Switch) */
    const val LIVE_CHATROOM_SWITCH_ID = "com.ss.android.ugc.aweme:id/z2a"

    /** 开直播设置页：连线模式 - 聊天室按钮 */
    const val LIVE_CHATROOM_MODE_BTN_ID = "com.ss.android.ugc.aweme:id/nj0"

    /** 开直播设置页：布局 - 9宫格按钮 (固定布局) */
    const val LIVE_CHATROOM_LAYOUT_9_BTN_ID = "com.ss.android.ugc.aweme:id/nbm"

    /** 开直播设置页：开始直播按钮 */
    const val LIVE_START_FINAL_BTN_ID = "com.ss.android.ugc.aweme:id/ce8"

    /** 开直播设置页：聊天室设置页返回按钮 */
    const val LIVE_CHATROOM_BACK_BTN_ID = "com.ss.android.ugc.aweme:id/1si"

    /** 开直播设置页：协议勾选框 */
    const val LIVE_AGREEMENT_CHECKBOX_ID = "com.ss.android.ugc.aweme:id/d0b"

    /** 主播直播间：主播信息容器 (含昵称、音浪) */
    const val LIVE_ANCHOR_INFO_ID = "com.ss.android.ugc.aweme:id/ans"

    /** 主播直播间：关闭直播按钮 */
    const val LIVE_ANCHOR_CLOSE_ID = "com.ss.android.ugc.aweme:id/cjk"

    /** 主播直播间：在线观众数按钮 */
    const val LIVE_ANCHOR_AUDIENCE_ID = "com.ss.android.ugc.aweme:id/omh"

    /** 结束直播确认弹窗：开始正式直播按钮（视频直播）/ 确定按钮（语音直播） */
    const val LIVE_CLOSE_CONFIRM_START_ID = "com.ss.android.ugc.aweme:id/o_n"

    /** 结束直播确认弹窗：结束直播/试播按钮（视频直播）/ 取消按钮（语音直播） */
    const val LIVE_CLOSE_CONFIRM_END_ID = "com.ss.android.ugc.aweme:id/o_o"

    /** 结束直播确认弹窗：取消按钮（视频直播专有） */
    const val LIVE_CLOSE_CONFIRM_CANCEL_ID = "com.ss.android.ugc.aweme:id/o_p"

    /** 结束直播确认弹窗：标题节点（语音直播专有，text="提示"） */
    const val LIVE_CLOSE_CONFIRM_TITLE_ID = "com.ss.android.ugc.aweme:id/o_7"

    // ── 语音聊天室直播间 ──────────────────────────────────────────────────

    /** 语音直播间：整体麦位区域容器（View，包含主播大头像和 2×4 麦位格子） */
    const val VOICE_LIVE_SEAT_AREA_ID = "com.ss.android.ugc.aweme:id/dhz"

    /** 语音直播间：主播大头像/背景波纹区域（ViewGroup，视频直播间无此节点，用于区分语音直播） */
    const val VOICE_LIVE_BG_WAVE_ID = "com.ss.android.ugc.aweme:id/bgw"

    /** 开直播设置页：底部 Tab 按钮通用 ID (用于“开直播”等) */
    const val LIVE_START_TAB_BTN_ID = "com.ss.android.ugc.aweme:id/2a7"

    /** 开直播设置页：顶部类型 Tab 按钮通用 ID (用于“视频”、“语音”等) */
    const val LIVE_TYPE_TAB_BTN_ID = "com.ss.android.ugc.aweme:id/cc1"

    /** 开直播设置页：底部工具栏图标下的标题 ID (用于“聊天室”等) */
    const val LIVE_TOOL_TITLE_ID = "com.ss.android.ugc.aweme:id/title"

    // ── 消息页面 (MESSAGES) 补充 ───────────────────────────────────────

    /** 消息页面的搜索按钮 */
    const val MESSAGES_SEARCH_BTN_ID = "com.ss.android.ugc.aweme:id/ka_"

    /** 消息页面的「发起聊天」/「创建群聊」按钮 */
    const val MESSAGES_CREATE_CHAT_BTN_ID = "com.ss.android.ugc.aweme:id/m07"

    /** 消息列表项中的标题（昵称/通知类型） */
    const val MESSAGES_ITEM_TITLE_ID = "com.ss.android.ugc.aweme:id/tv_title"

    /** 消息列表项中的时间 */
    const val MESSAGES_ITEM_TIME_ID = "com.ss.android.ugc.aweme:id/0wl"

    /** 消息列表项中的摘要（最后一条消息） */
    const val MESSAGES_ITEM_SUMMARY_ID = "com.ss.android.ugc.aweme:id/yb2"

    /** 消息列表项中的未读数数字 */
    const val MESSAGES_ITEM_UNREAD_COUNT_ID = "com.ss.android.ugc.aweme:id/v38"

    // ── 连线管理面板 / 聊天室设置 ─────────────────────────────────────

    /** 连线管理面板：右上角设置按钮（扳手图标） */
    const val CONNECT_PANEL_SETTINGS_BTN_ID = "com.ss.android.ugc.aweme:id/oxw"

    /** 连线管理面板：关闭按钮 */
    const val CONNECT_PANEL_CLOSE_BTN_ID = "com.ss.android.ugc.aweme:id/1si"

    /** 聊天室设置页：左上角返回按钮（注意：不要误认为是设置项） */
    const val CHATROOM_SETTINGS_BACK_BTN_ID = "com.ss.android.ugc.aweme:id/aor"

    /** 聊天室设置页：标题文字（用于识别当前所在的设置层级） */
    const val CHATROOM_SETTINGS_TITLE_ID = "com.ss.android.ugc.aweme:id/vz6"

    // ── 连线管理面板 - 申请消息 ─────────────────────────────────────

    /** 申请列表 RecyclerView（scrollable，包含子Tab头 + 用户行 + 底部提示） */
    const val CONNECT_PANEL_LIST_ID = "com.ss.android.ugc.aweme:id/woj"

    /** 申请列表内的子Tab头行（普通连线/抢先连线 切换） */
    const val CONNECT_PANEL_SUB_TAB_ID = "com.ss.android.ugc.aweme:id/s=q"

    /** "普通连线 N" Tab（text 含申请数量，注意数字可能有延迟） */
    const val CONNECT_PANEL_NORMAL_TAB_ID = "com.ss.android.ugc.aweme:id/ev4"

    /** "抢先连线 N" Tab */
    const val CONNECT_PANEL_RUSH_TAB_ID = "com.ss.android.ugc.aweme:id/s=n"

    /** 申请列表项中的用户名 */
    const val CONNECT_PANEL_USERNAME_ID = "com.ss.android.ugc.aweme:id/tv_name"

    /** 申请列表项中的关系标签（如"朋友"） */
    const val CONNECT_PANEL_RELATION_ID = "com.ss.android.ugc.aweme:id/2n2"

    /** 申请列表项中的申请时间（如"刚刚"） */
    const val CONNECT_PANEL_TIME_ID = "com.ss.android.ugc.aweme:id/27q"

    /** 申请列表项中的"接受"按钮（clickable） */
    const val CONNECT_PANEL_ACCEPT_BTN_ID = "com.ss.android.ugc.aweme:id/th="

    /** 申请列表项中的用户头像 */
    const val CONNECT_PANEL_AVATAR_ID = "com.ss.android.ugc.aweme:id/j0k"

    /** 申请列表底部"已经到底啦"提示（到底哨兵，用于滚动终止判断） */
    const val CONNECT_PANEL_BOTTOM_HINT_ID = "com.ss.android.ugc.aweme:id/2no"
}
