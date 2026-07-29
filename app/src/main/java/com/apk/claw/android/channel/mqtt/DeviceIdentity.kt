package com.apk.claw.android.channel.mqtt

import android.os.Build
import com.apk.claw.android.BuildConfig
import com.apk.claw.android.utils.KVUtils
import java.util.UUID

/**
 * 持久化的设备身份标识。
 *
 * device_id 首次生成后写入 MMKV，重装 App 会变更（可接受：云端视作新设备）。
 */
object DeviceIdentity {

    private const val KEY_DEVICE_ID = "KEY_MQTT_DEVICE_ID"

    // ── A2A 标识规范 ──────────────────────────────────────────────────────────
    // 三级结构：{org_id}/{unit_id}/{agent_id}
    // e.g.  com.apkclaw/devices/e58455d3-6f6f-4f5a-b106-6fbe0e0b746f
    const val A2A_ORG  = "com.swarmclaw"
    const val A2A_UNIT = "devices"

    val deviceId: String by lazy {
        val stored = KVUtils.getString(KEY_DEVICE_ID, "")
        if (stored.isNotEmpty()) {
            stored
        } else {
            val newId = UUID.randomUUID().toString()
            KVUtils.putString(KEY_DEVICE_ID, newId)
            newId
        }
    }

    /** 完整 A2A Agent 标识，格式：swarmclaw://{org}/{unit}/{username} */
    val agentId: String get() = "swarmclaw://$A2A_ORG/$A2A_UNIT/${KVUtils.getMqttUsername()}"

    // ── 心跳载荷（私有格式，向下兼容）────────────────────────────────────────
    fun toHeartbeatMap(status: String, currentTaskId: String?): Map<String, Any?> = mapOf(
        "device_id"       to deviceId,
        "status"          to status,
        "current_task_id" to currentTaskId,
        "brand"           to Build.BRAND,
        "model"           to Build.MODEL,
        "android_ver"     to Build.VERSION.RELEASE,
        "app_version"     to BuildConfig.VERSION_NAME,
        "username"        to KVUtils.getMqttUsername(),
    )

    // ── A2A Agent Card（符合 EMQX 6.2 validate_schema 校验要求）──────────────
    // 必填字段：name / description / version / supportedInterfaces /
    //           capabilities / defaultInputModes / defaultOutputModes / skills
    // skills 每项必须含 id / name / description / tags
    fun toAgentCard(status: String, currentTaskId: String?): Map<String, Any?> {
        val brokerHost = KVUtils.getMqttBrokerUrl()
            .removePrefix("tcp://").removePrefix("ssl://")
        return mapOf(
            "name"        to KVUtils.getMqttUsername(),
            "description" to "SwarmClaw 抖音自动化执行 Agent，支持账号养护和内容调研",
            "version"     to BuildConfig.VERSION_NAME,

            // EMQX 6.2 schema 要求：protocolBinding 必须为 "JSONRPC"
            "supportedInterfaces" to listOf(
                mapOf(
                    "url"             to "mqtt://$brokerHost",
                    "protocolBinding" to "JSONRPC",
                    "protocolVersion" to "1.0",
                )
            ),

            // EMQX 6.2 schema 要求：capabilities 使用空对象（不含额外字段）
            "capabilities" to emptyMap<String, Any>(),

            // EMQX 6.2 必填：defaultInputModes / defaultOutputModes
            "defaultInputModes"  to listOf("text/plain"),
            "defaultOutputModes" to listOf("text/plain"),

            // EMQX 6.2 必填：skills（不可为空，每项必须含 id/name/description/tags）
            // metadata 字段放入 skill 的 tags 或通过 description 传递
            "skills" to listOf(
                mapOf("id" to "browse_feed",    "name" to "浏览信息流",   "description" to "滚动抖音信息流，根据 Persona 进行点赞/评论/关注", "tags" to listOf("douyin", "browse",   "device:$deviceId", "status:$status")),
                mapOf("id" to "search_content", "name" to "搜索内容",     "description" to "按关键词搜索抖音内容并执行指定互动操作",           "tags" to listOf("douyin", "search",  "brand:${Build.BRAND}")),
                mapOf("id" to "visit_author",   "name" to "访问作者主页", "description" to "访问指定账号主页，支持关注/互动",                   "tags" to listOf("douyin", "author",  "model:${Build.MODEL}")),
                mapOf("id" to "interact_live",  "name" to "直播互动",     "description" to "进入直播间，支持点赞/评论",                         "tags" to listOf("douyin", "live",    "android:${Build.VERSION.RELEASE}")),
                mapOf("id" to "collect_data",   "name" to "数据采集",     "description" to "采集关键词下的评论、视频等结构化数据",               "tags" to listOf("douyin", "data",    "user:${KVUtils.getMqttUsername()}")),
            ),
        )
    }

    /** LWT 离线载荷：断线时由 EMQX 自动发布到 discovery topic（符合 A2A schema）*/
    fun toOfflineCard(): Map<String, Any?> = mapOf(
        "name"               to KVUtils.getMqttUsername(),
        "description"        to "SwarmClaw offline agent",
        "version"            to "0.0.1",
        "supportedInterfaces" to listOf(
            mapOf("url" to "mqtt://", "protocolBinding" to "JSONRPC", "protocolVersion" to "1.0")
        ),
        "capabilities"       to emptyMap<String, Any>(),
        "defaultInputModes"  to listOf("text/plain"),
        "defaultOutputModes" to listOf("text/plain"),
        "skills"             to listOf(
            mapOf("id" to "offline", "name" to "Offline", "description" to "Device is offline", "tags" to listOf("offline", "device:$deviceId")),
        ),
    )
}
