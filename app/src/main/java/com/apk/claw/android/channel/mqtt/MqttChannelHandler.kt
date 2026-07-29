package com.apk.claw.android.channel.mqtt

import android.util.Log
import com.apk.claw.android.TaskOrchestrator
import com.apk.claw.android.channel.Channel
import com.apk.claw.android.channel.ChannelHandler
import com.apk.claw.android.channel.ConnectionStateAwareChannelHandler
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.utils.KVUtils
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.logging.LoggerFactory
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

/**
 * MQTT Channel Handler（使用纯 Java Paho 客户端，无 Android Service / Room 依赖）
 *
 * 私有格式 Topic（向下兼容）：
 *   订阅  devices/{device_id}/tasks   ← 旧格式任务下发
 *   订阅  devices/{device_id}/cancel  ← 旧格式取消任务
 *   发布  devices/{device_id}/heartbeat → 状态心跳（30s）
 *   发布  devices/{device_id}/events   → 中间消息
 *   发布  devices/{device_id}/results  → 任务最终结果
 *
 * A2A 标准 Topic（EMQX 6.2.0 A2A Registry）：
 *   发布  $a2a/v1/discovery/com.apkclaw/devices/{device_id}  → Agent Card（保留消息）
 *   订阅  $a2a/v1/request/com.apkclaw/devices/{device_id}   ← Hermes 下发 A2A 任务
 *   发布  $a2a/v1/event/com.apkclaw/devices/{device_id}     → 流式进度
 *   LWT   $a2a/v1/discovery/com.apkclaw/devices/{device_id}  → 离线状态（断线自动发布）
 */
class MqttChannelHandler : ChannelHandler, ConnectionStateAwareChannelHandler {

    override val channel: Channel = Channel.MQTT

    private val TAG = "MqttChannelHandler"
    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val deviceId = DeviceIdentity.deviceId

    private var mqttClient: MqttAsyncClient? = null
    private var heartbeatJob: Job? = null
    @Volatile private var connectGeneration = 0L

    @Volatile private var currentTaskId: String? = null
    @Volatile private var connected = false
    @Volatile private var connecting = false

    data class LoginSessionSnapshot(
        val expiresAtMillis: Long,
        val mqttUsername: String,
        val mqttPassword: String,
    )

    // ── 私有格式 Topic ────────────────────────────────────────────────────────
    private val taskTopic      get() = "devices/$deviceId/tasks"
    private val cancelTopic    get() = "devices/$deviceId/cancel"
    private val heartbeatTopic get() = "devices/$deviceId/heartbeat"
    private val eventsTopic    get() = "devices/$deviceId/events"
    private val resultsTopic   get() = "devices/$deviceId/results"

    // ── A2A 标准 Topic（EMQX 6.2.0）────────────────────────────────────────
    // agent 路径使用 username，方便云端按账号寻址（username 全局唯一）
    private val a2aAgentPath get() =
        "${DeviceIdentity.A2A_ORG}/${DeviceIdentity.A2A_UNIT}/${KVUtils.getMqttUsername()}"
    private val a2aDiscoveryTopic get() = "\$a2a/v1/discovery/$a2aAgentPath"
    private val a2aRequestTopic   get() = "\$a2a/v1/request/$a2aAgentPath"
    private val a2aEventTopic     get() = "\$a2a/v1/event/$a2aAgentPath"

    // ─────────────────────────────────────────────────────────────────────────

    override fun isConnected(): Boolean = connected && (mqttClient?.isConnected == true)

    override fun isConnecting(): Boolean = connecting

    override fun init() {
        val brokerUrl = KVUtils.getMqttBrokerUrl()
        if (!shouldInitConnection(
                brokerUrl = brokerUrl,
                manualConfigured = KVUtils.isMqttManuallyConfigured(),
                session = KVUtils.readLoginSession()?.let {
                    LoginSessionSnapshot(
                        expiresAtMillis = it.expiresAtMillis,
                        mqttUsername = it.mqttUsername,
                        mqttPassword = it.mqttPassword,
                    )
                },
                currentMqttUsername = KVUtils.getMqttUsername(),
                currentMqttPassword = KVUtils.getMqttPassword(),
                nowMillis = System.currentTimeMillis(),
                refreshAheadMillis = 24L * 60L * 60L * 1000L,
            )
        ) {
            Log.i(TAG, "MQTT 登录态凭证未恢复，跳过初始化")
            return
        }
        scope.launch { connect(brokerUrl) }
    }

    override fun disconnect() {
        connectGeneration++
        heartbeatJob?.cancel()
        safeCloseMqttClient(mqttClient)
        mqttClient = null
        connected = false
        connecting = false
    }

    override fun reinitFromStorage() {
        disconnect()
        init()
    }

    /** 发布中间消息到 events topic。messageID == task_id。*/
    override fun sendMessage(content: String, messageID: String) {
        val payload = gson.toJson(
            mapOf("task_id" to messageID, "type" to "message", "content" to content)
        )
        publish(eventsTopic, payload, qos = 0)
    }

    override fun sendImage(imageBytes: ByteArray, messageID: String) {
        Log.d(TAG, "sendImage: 不通过 MQTT 转发 (task=$messageID)")
    }

    override fun sendFile(file: java.io.File, messageID: String) {
        Log.d(TAG, "sendFile: 不通过 MQTT 转发 (task=$messageID)")
    }

    // ─────────────────────────────────────────────────────────────────────────

    private fun connect(brokerUrl: String) {
        // 防止多线程并发调用产生"连接风暴"：同时只允许一个 connect 流程在进行，已连接时不再重建同 clientId 连接。
        if (!shouldStartConnect(connecting = connecting, isCurrentlyConnected = isConnected())) {
            Log.w(TAG, "connect() 跳过：connecting=$connecting isConnected=${isConnected()}")
            return
        }
        connecting = true
        val generation = ++connectGeneration
        try {
            disablePahoJulLogging()
            // A2A Registry 要求 Client ID 格式必须为 {org_id}/{unit_id}/{agent_id}
            // 否则 EMQX 校验 discovery topic 与 Client ID 不匹配，拒绝注册 Agent Card
            val clientId = "${DeviceIdentity.A2A_ORG}/${DeviceIdentity.A2A_UNIT}/${KVUtils.getMqttUsername()}"

            // 关闭旧连接，避免旧 client 与新 client 同时持有相同 clientId
            // 注意：不能先 disconnect()（异步）再 close(true)（强制销毁内部 Vector），
            // 两者并发会导致 Paho ClientState.quiesce() NPE crash。
            // 使用 disconnect(quiesceTimeout=0) 跳过等待，再 close(false) 安全释放。
            safeCloseMqttClient(mqttClient)

            val client = MqttAsyncClient(brokerUrl, clientId, MemoryPersistence())
            mqttClient = client

            client.setCallback(object : MqttCallback {
                override fun connectionLost(cause: Throwable?) {
                    if (generation != connectGeneration || mqttClient !== client) {
                        Log.w(TAG, "忽略旧 MQTT 连接断开回调: ${cause?.message}")
                        return
                    }
                    connected = false
                    Log.w(TAG, "连接断开: ${cause?.message}")
                    // connecting 已经是 false（onSuccess 时已清除），可以安全重连
                    scope.launch {
                        delay(5_000)
                        if (generation == connectGeneration && mqttClient === client) {
                            connect(brokerUrl)
                        }
                    }
                }

                override fun messageArrived(topic: String, message: MqttMessage) {
                    onMessageArrived(topic, String(message.payload))
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            })

            val offlinePayload = gson.toJson(DeviceIdentity.toOfflineCard()).toByteArray()

            val opts = MqttConnectOptions().apply {
                // 禁用 Paho 内置自动重连：我们在 connectionLost 回调中手动重连，
                // 两者叠加会导致同一 clientId 的多个连接互踢，产生无限重连风暴
                isAutomaticReconnect = false
                isCleanSession = true
                keepAliveInterval = 60
                connectionTimeout = 30
                val user = KVUtils.getMqttUsername()
                if (user.isNotEmpty()) {
                    userName = user
                    password = KVUtils.getMqttPassword().toCharArray()
                }
                // LWT：断线时 EMQX 自动发布离线状态到 A2A discovery topic（保留消息）
                setWill(a2aDiscoveryTopic, offlinePayload, 1, true)
            }

            client.connect(opts, null, object : IMqttActionListener {
                override fun onSuccess(asyncActionToken: IMqttToken?) {
                    if (generation != connectGeneration || mqttClient !== client) {
                        Log.w(TAG, "忽略旧 MQTT 连接成功回调")
                        return
                    }
                    connected = true
                    connecting = false   // 连接成功，解锁，允许后续断线重连
                    Log.i(TAG, "MQTT 已连接: $brokerUrl (clientId=$clientId)")
                    subscribe()
                    publishAgentCard()
                    startHeartbeat()
                }

                override fun onFailure(asyncActionToken: IMqttToken?, exception: Throwable?) {
                    if (generation != connectGeneration || mqttClient !== client) {
                        Log.w(TAG, "忽略旧 MQTT 连接失败回调: ${exception?.message}")
                        return
                    }
                    connected = false
                    connecting = false   // 连接失败，解锁后延迟重试
                    Log.e(TAG, "MQTT 连接失败: ${exception?.message}")
                    scope.launch {
                        delay(5_000)
                        if (generation == connectGeneration && mqttClient === client) {
                            connect(brokerUrl)
                        }
                    }
                }
            })
        } catch (e: Exception) {
            connecting = false           // 异常时也要解锁
            Log.e(TAG, "connect() 异常: ${e.message}", e)
        }
    }

    private fun subscribe() {
        try {
            // 私有格式（向下兼容）
            mqttClient?.subscribe(taskTopic, 1)
            mqttClient?.subscribe(cancelTopic, 1)
            // A2A 标准格式（EMQX 6.2.0）
            mqttClient?.subscribe(a2aRequestTopic, 1)
            Log.i(TAG, "已订阅: $taskTopic, $cancelTopic, $a2aRequestTopic")
        } catch (e: Exception) {
            Log.e(TAG, "subscribe 失败: ${e.message}")
        }
    }

    private fun onMessageArrived(topic: String, payload: String) {
        Log.d(TAG, "← [$topic] ${payload.take(200)}")
        try {
            when (topic) {
                taskTopic       -> handleTask(payload)
                cancelTopic     -> handleCancel(payload)
                a2aRequestTopic -> handleA2aTask(payload)
            }
        } catch (e: Exception) {
            Log.e(TAG, "处理消息异常 [$topic]: ${e.message}", e)
        }
    }

    /** 私有格式任务处理（向下兼容） */
    private fun handleTask(payload: String) {
        @Suppress("UNCHECKED_CAST")
        val data = gson.fromJson(payload, Map::class.java) as Map<String, Any>
        val taskId    = data["task_id"] as? String ?: return
        val userQuery = data["user_query"] as? String ?: return

        currentTaskId = taskId
        Log.i(TAG, "收到任务(私有格式): id=$taskId query=${userQuery.take(80)}")
        publishAgentCard("busy")
        ChannelManager.dispatchMessage(Channel.MQTT, userQuery, taskId)
    }

    private fun handleCancel(payload: String) {
        @Suppress("UNCHECKED_CAST")
        val data = gson.fromJson(payload, Map::class.java) as Map<String, Any>
        val taskId = data["task_id"] as? String
        Log.i(TAG, "收到私有格式取消信号: task=$taskId")
        TaskOrchestrator.cancelCallback?.invoke(taskId)
    }

    /**
     * A2A 标准格式任务处理（JSON-RPC 2.0）
     *
     * 期望格式：
     * {
     *   "jsonrpc": "2.0",
     *   "id": "req-xxx",
     *   "method": "tasks/send",
     *   "params": {
     *     "id": "task-xxx",
     *     "message": {
     *       "role": "user",
     *       "parts": [
     *         {"type": "text", "text": "...任务指令..."},
     *         {"type": "data", "data": {...附加参数...}}
     *       ]
     *     }
     *   }
     * }
     */
    @Suppress("UNCHECKED_CAST")
    private fun handleA2aTask(payload: String) {
        val root = runCatching {
            gson.fromJson(payload, Map::class.java) as Map<String, Any>
        }.getOrNull() ?: run {
            Log.e(TAG, "A2A 任务格式解析失败")
            return
        }

        val method = root["method"] as? String

        // tasks/cancel：Hermes 要求中止当前任务
        if (method == "tasks/cancel") {
            val params = root["params"] as? Map<*, *>
            val cancelTaskId = params?.get("id") as? String ?: ""
            Log.i(TAG, "收到 A2A tasks/cancel: taskId=$cancelTaskId, currentTaskId=$currentTaskId")

            if (cancelTaskId.isNotEmpty() && cancelTaskId == currentTaskId) {
                // 任务正在运行且 ID 匹配 → 触发取消，最终由 onComplete(CANCELLED) 发布回执
                TaskOrchestrator.cancelCallback?.invoke(cancelTaskId)
            } else {
                // 任务已结束、不存在或 ID 不匹配 → 立即回执，否则调用方会一直等待
                val msg = if (cancelTaskId == currentTaskId)
                    "Task is not currently running"
                else
                    "Task not found or already completed"
                Log.w(TAG, "cancel 无效: $msg (cancel=$cancelTaskId current=$currentTaskId)")
                publishA2aStatus(cancelTaskId, "cancelled", msg)
            }
            return
        }

        if (method != "tasks/send") {
            Log.d(TAG, "A2A 消息 method=$method，忽略")
            return
        }

        val params    = root["params"] as? Map<String, Any> ?: return
        val taskId    = params["id"] as? String ?: return
        val message   = params["message"] as? Map<String, Any> ?: return
        val parts     = message["parts"] as? List<*> ?: return

        // 提取第一个 text part 作为主指令
        val userQuery = parts.filterIsInstance<Map<String, Any>>()
            .firstOrNull { it["type"] == "text" }
            ?.get("text") as? String
            ?: return

        // 可选：提取附加 data（persona、信息素信号等）
        val extraData = parts.filterIsInstance<Map<String, Any>>()
            .firstOrNull { it["type"] == "data" }
            ?.get("data") as? Map<String, Any>

        // 提取 params.metadata（session_id / plan_id）
        val metaMap   = params["metadata"] as? Map<*, *>
        val sessionId = metaMap?.get("session_id") as? String ?: ""
        val planId    = metaMap?.get("plan_id")    as? String ?: ""

        currentTaskId = taskId
        Log.i(TAG, "收到 A2A 任务: id=$taskId query=${userQuery.take(80)}" +
                   (if (sessionId.isNotEmpty()) " session=$sessionId" else "") +
                   (if (planId.isNotEmpty())    " plan=$planId"       else "") +
                   (if (extraData != null)      " data=${extraData.keys}" else ""))

        // 立即发布 Agent Card 忙碌状态，避免延迟期间云端重复派发任务
        publishAgentCard("busy")

        // 发布 A2A working 状态回执
        publishA2aStatus(taskId, "working")

        // 将 A2A 扩展字段通过 extraMetadata 传入任务上下文
        val extraMetadata = buildA2aExtraMetadata(
            a2aId = KVUtils.getMqttUsername(),
            sessionId = sessionId,
            planId = planId,
            extraData = extraData,
            gson = gson,
        )

        // 复用现有通道管道
        ChannelManager.dispatchMessage(Channel.MQTT, userQuery, taskId, extraMetadata)
    }

    /**
     * 发布 A2A Agent Card 到 discovery topic（保留消息，QoS 1）。
     * EMQX A2A Registry 收到后即注册该 Agent，任何订阅者立即可见。
     */
    private fun publishAgentCard(status: String = "idle") {
        val card = DeviceIdentity.toAgentCard(status, currentTaskId)
        val json = gson.toJson(card)
        Log.i(TAG, "Agent Card JSON: $json")
        publish(a2aDiscoveryTopic, json, qos = 1, retained = true)
        Log.i(TAG, "Agent Card 已注册: $a2aDiscoveryTopic status=$status")
    }

    /**
     * 发布 A2A 任务状态到 event topic。
     *
     * 最终结果时，将 callTrace（Langfuse batch 格式）附在 data part 的 langfuse_batch 字段中。
     * 后台服务器解析后可直接 POST {"batch": [...]} 到 Langfuse ingestion API。
     */
    private fun publishA2aStatus(
        taskId:         String,
        state:          String,
        message:        String?                                              = null,
        callTrace:      List<com.apk.claw.android.log.LangfuseEventEnvelope>? = null,
        totalTokens:    Int                                                  = 0,
        originalStatus: String?                                              = null,
    ) {
        val parts = mutableListOf<Map<String, Any>>()
        if (message != null) {
            parts.add(mapOf("type" to "text", "text" to message))
        }

        val dataMap = mutableMapOf<String, Any>()
        if (!callTrace.isNullOrEmpty()) {
            // 封装为 Langfuse batch 格式，后台可直接转发
            dataMap["langfuse_batch"] = mapOf("batch" to callTrace)
        }
        if (totalTokens > 0)    dataMap["total_tokens"]    = totalTokens
        if (originalStatus != null) dataMap["original_status"] = originalStatus

        if (dataMap.isNotEmpty()) {
            parts.add(mapOf("type" to "data", "data" to dataMap))
        }

        val params = buildMap<String, Any> {
            put("id", taskId)
            put("status", mapOf("state" to state))
            if (parts.isNotEmpty()) {
                put("message", mapOf("role" to "agent", "parts" to parts))
            }
        }

        val payload = gson.toJson(mapOf(
            "jsonrpc" to "2.0",
            "method"  to "tasks/update",
            "params"  to params,
        ))
        publish(a2aEventTopic, payload, qos = 1)
    }

    override fun onTaskComplete(
        taskId:      String,
        taskStatus:  String,
        finalReply:  String,
        callTrace:   List<com.apk.claw.android.log.LangfuseEventEnvelope>,
        totalTokens: Int,
    ) {
        // 私有格式结果（向下兼容）
        val payload = gson.toJson(
            mapOf(
                "task_id"     to taskId,
                "status"      to taskStatus,
                "final_reply" to finalReply,
            )
        )
        publish(resultsTopic, payload, qos = 1)

        // A2A 格式结果（发布完成状态 + Langfuse batch 到 event topic）
        val a2aState = when (taskStatus) {
            "COMPLETE", "FINISH" -> "completed"
            "CANCELLED"          -> "cancelled"
            else                 -> "failed"  // MAX_ITER / ERROR / DIALOG_BLOCKED
        }
        publishA2aStatus(taskId, a2aState, finalReply.take(1500), callTrace, totalTokens, taskStatus)

        currentTaskId = null
        publishAgentCard("idle")
        Log.i(TAG, "结果已发布: task=$taskId status=$taskStatus trace=${callTrace.size}条 tokens=$totalTokens")
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                val status = if (currentTaskId != null) "busy" else "idle"
                // 私有格式心跳（向下兼容）
                val hb = DeviceIdentity.toHeartbeatMap(status, currentTaskId)
                publish(heartbeatTopic, gson.toJson(hb), qos = 0)
                // 同步刷新 A2A Agent Card 状态（每 60s 刷新一次，保持在线状态最新）
                if (System.currentTimeMillis() % 60_000 < 30_000) {
                    publishAgentCard(status)
                }
                delay(30_000)
            }
        }
    }

    /**
     * Paho Java 客户端默认使用 java.util.logging + 内部 ResourceBundle。
     * R8 会裁剪掉 JAR 内的 .properties 文件，导致 MissingResourceException。
     * 通过 LoggerFactory.setLogger(className) 注入 NoOpPahoLogger，
     * Paho 会用反射实例化该类，完全跳过 MessageCatalog 资源文件加载。
     */
    companion object {
        internal fun shouldStartConnect(connecting: Boolean, isCurrentlyConnected: Boolean): Boolean {
            return !connecting && !isCurrentlyConnected
        }

        internal fun buildA2aExtraMetadata(
            a2aId: String,
            sessionId: String,
            planId: String,
            extraData: Map<String, Any>?,
            gson: Gson = Gson(),
        ): Map<String, String> {
            return buildMap {
                put("a2a_id", a2aId)
                if (sessionId.isNotEmpty()) put("session_id", sessionId)
                if (planId.isNotEmpty()) put("plan_id", planId)
                if (!extraData.isNullOrEmpty()) {
                    put("a2a_data_json", gson.toJson(extraData))
                }
            }
        }

        /**
         * 登录态托管的 MQTT 凭证必须等到 restore/refresh 完成后再消费；
         * 只有手动配置的 broker 允许脱离登录态直接初始化。
         */
        internal fun shouldInitConnection(
            brokerUrl: String,
            manualConfigured: Boolean,
            session: MqttChannelHandler.LoginSessionSnapshot?,
            currentMqttUsername: String,
            currentMqttPassword: String,
            nowMillis: Long,
            refreshAheadMillis: Long,
        ): Boolean {
            if (brokerUrl.isBlank()) return false
            if (manualConfigured) return true
            if (session == null) {
                return currentMqttUsername.isNotBlank() && currentMqttPassword.isNotBlank()
            }
            val needsRefresh = session.expiresAtMillis - nowMillis <= refreshAheadMillis
            if (needsRefresh) {
                return currentMqttUsername.isNotBlank() && currentMqttPassword.isNotBlank()
            }
            return session.mqttUsername.isNotBlank() && session.mqttPassword.isNotBlank()
        }
    }

    private fun disablePahoJulLogging() {
        try {
            LoggerFactory.setLogger(NoOpPahoLogger::class.java.name)
        } catch (e: Exception) {
            Log.w(TAG, "disablePahoJulLogging 失败 (可忽略): ${e.message}")
        }
    }

    private fun publish(topic: String, payload: String, qos: Int = 1, retained: Boolean = false) {
        try {
            if (mqttClient?.isConnected == true) {
                val msg = MqttMessage(payload.toByteArray()).apply {
                    this.qos      = qos
                    this.isRetained = retained
                }
                mqttClient?.publish(topic, msg)
            }
        } catch (e: Exception) {
            Log.w(TAG, "publish 失败 [$topic]: ${e.message}")
        }
    }

    /**
     * 安全关闭 Paho MqttAsyncClient，避免 ClientState.quiesce() NPE crash。
     *
     * 根本原因：disconnect() 是异步的，会在后台启动 DisconnectBG 线程清理内部 Vector；
     * 若紧接着调用 close(true)（强制模式），会把内部状态提前置 null，
     * 导致 DisconnectBG 线程调用 Vector.clear() 时抛出 NullPointerException 使 App 崩溃。
     *
     * 修复：disconnect(quiesceTimeout=0) 跳过排队等待，让断开操作尽快完成，
     * 再用 close(false) 以非强制模式释放资源，两者不产生竞争。
     */
    private fun safeCloseMqttClient(client: MqttAsyncClient?) {
        if (client == null) return
        try {
            client.disconnect(0)  // quiesceTimeout=0：不等待 in-flight 消息，立即触发断开
        } catch (_: Exception) {}
        try {
            client.close(false)   // force=false：非强制关闭，等 DisconnectBG 自然结束
        } catch (_: Exception) {}
    }
}

