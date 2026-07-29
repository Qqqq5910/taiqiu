package com.apk.claw.android.core

/**
 * 页面语义快照中的交互元素。
 */
data class SemanticElement(
    /** 语义 ID，如 "like_btn" / "follow_btn" */
    val id: String,
    /** 展示标签，如 "点赞" / "评论(1203)" */
    val label: String,
    /** 当前状态，如 "liked" / "not_followed"；无状态则为 null */
    val state: String?,
    /** 完整 resource-id，供 click_by_id 使用 */
    val resourceId: String?,
    /** 操作说明，如 "call like_video()  OR  click_by_id(id='...')" */
    val how: String,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "id"          to id,
        "label"       to label,
        "state"       to state,
        "resource_id" to resourceId,
        "how"         to how,
    )
}
