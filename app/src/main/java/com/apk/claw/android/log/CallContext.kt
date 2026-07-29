package com.apk.claw.android.log

import android.os.Build
import com.apk.claw.android.BuildConfig

/**
 * 一次任务执行的上下文，通过 ThreadLocal 绑定到执行线程。
 * CallTracer 的所有 record/track 方法自动从 ThreadLocal 读取，无需手动传参。
 */
data class CallContext(
    val runId:        String,
    val userQuery:    String,
    val channel:      String,
    val feishuUserId: String,
    val deviceBrand:  String = Build.BRAND,
    val deviceModel:  String = Build.MODEL,
    val appVersion:   String = BuildConfig.VERSION_NAME,
    // A2A 扩展字段（MQTT 通道专用，其他通道为空串）
    val a2aId:    String = "",   // MQTT username，即 Agent 的 A2A 标识
    val sessionId: String = "",  // Hermes 会话 ID（来自 params.metadata.session_id）
    val planId:    String = "",  // 计划 ID（来自 params.metadata.plan_id）
)
