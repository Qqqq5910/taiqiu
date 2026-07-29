package com.apk.claw.android.channel

import com.apk.claw.android.channel.dingtalk.DingTalkChannelHandler
import com.apk.claw.android.channel.discord.DiscordChannelHandler
import com.apk.claw.android.channel.feishu.FeiShuChannelHandler
import com.apk.claw.android.channel.lark.LarkChannelHandler
import com.apk.claw.android.channel.mqtt.MqttChannelHandler
import com.apk.claw.android.channel.qqbot.QQChannelHandler
import com.apk.claw.android.channel.telegram.TelegramChannelHandler
import com.apk.claw.android.utils.XLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

enum class Channel(val displayName: String) {
    DINGTALK("DingTalk"),
    FEISHU("FeiShu"),
    LARK("Lark"),
    QQ("QQ"),
    DISCORD("Discord"),
    TELEGRAM("Telegram"),
    MQTT("MQTT"),
}

object ChannelManager {

    private const val TAG = "ChannelManager"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient()

    private val lock = Any()
    private val handlers = mutableMapOf<Channel, ChannelHandler>()
    private var messageListener: OnMessageReceivedListener? = null
    private var pendingMqttReinit = false

    /**
     * 收到消息的回调接口
     */
    interface OnMessageReceivedListener {
        fun onMessageReceived(
            channel:       Channel,
            message:       String,
            messageID:     String,
            extraMetadata: Map<String, String> = emptyMap(),
        )
    }

    @JvmStatic
    fun setOnMessageReceivedListener(listener: OnMessageReceivedListener?) {
        synchronized(lock) {
            this.messageListener = listener
        }
    }

    /**
     * 初始化所有通道，在 Application.onCreate() 中调用即可。
     */
    @JvmStatic
    @JvmOverloads
    fun init(
        dingtalkAppKey: String? = null,
        dingtalkAppSecret: String? = null,
        feishuAppId: String? = null,
        feishuAppSecret: String? = null,
        larkAppId: String? = null,
        larkAppSecret: String? = null,
        qqAppId: String? = null,
        qqAppSecret: String? = null,
        discordBotToken: String? = null,
        telegramBotToken: String? = null
    ) {
        val initializedHandlers = linkedMapOf<Channel, ChannelHandler>(
            Channel.DINGTALK to DingTalkChannelHandler(
                scope, httpClient,
                dingtalkAppKey?.takeIf { it.isNotEmpty() } ?: "",
                dingtalkAppSecret?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.FEISHU to FeiShuChannelHandler(
                scope,
                feishuAppId?.takeIf { it.isNotEmpty() } ?: "",
                feishuAppSecret?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.LARK to LarkChannelHandler(
                scope,
                larkAppId?.takeIf { it.isNotEmpty() } ?: "",
                larkAppSecret?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.QQ to QQChannelHandler(
                scope,
                qqAppId?.takeIf { it.isNotEmpty() } ?: "",
                qqAppSecret?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.DISCORD to DiscordChannelHandler(
                scope,
                discordBotToken?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.TELEGRAM to TelegramChannelHandler(
                scope, httpClient,
                telegramBotToken?.takeIf { it.isNotEmpty() } ?: "",
            ),
            Channel.MQTT to MqttChannelHandler(),
        )

        val mqttReinitAfterInit = synchronized(lock) {
            handlers.clear()
            handlers.putAll(initializedHandlers)
            pendingMqttReinit.also { pendingMqttReinit = false }
        }

        initializedHandlers.values.forEach { it.init() }
        if (mqttReinitAfterInit) {
            initializedHandlers[Channel.MQTT]?.reinitFromStorage()
        }
    }

    /**
     * 从 MMKV 重新读取配置并初始化所有通道（用户保存配置后调用）
     */
    @JvmStatic
    fun reinitFromStorage() {
        handlersSnapshot().values.forEach { it.reinitFromStorage() }
    }

    /**
     * 仅重连未连接的通道（网络恢复时调用，不影响已正常运行的通道）
     */
    @JvmStatic
    fun reconnectIfNeeded() {
        val snapshot = handlersSnapshot()
        if (snapshot.isEmpty() || !snapshot.containsKey(Channel.MQTT)) {
            markPendingMqttReinit("reconnect_if_needed_before_init")
        }
        snapshot.forEach { (channel, handler) ->
            if (channel == Channel.MQTT) {
                ensureMqttConnectedIfEligible("reconnect_if_needed")
                return@forEach
            }
            if (!handler.isConnected()) {
                handler.reinitFromStorage()
            }
        }
    }

    @JvmStatic
    @JvmOverloads
    fun ensureMqttConnectedIfEligible(reason: String, forceReconnect: Boolean = false) {
        val mqttHandler = synchronized(lock) {
            handlers[Channel.MQTT].also { handler ->
                if (handler == null) {
                    pendingMqttReinit = true
                }
            }
        }
        if (mqttHandler == null) {
            return
        }
        if (!forceReconnect && mqttHandler.isConnected()) {
            return
        }
        if (!forceReconnect && (mqttHandler as? ConnectionStateAwareChannelHandler)?.isConnecting() == true) {
            return
        }
        val action = if (forceReconnect) "强制重连" else "条件化重连"
        mqttHandler.reinitFromStorage()
    }

    @JvmStatic
    fun reinitDingTalkFromStorage() {
        handlerSnapshot(Channel.DINGTALK)?.reinitFromStorage()
    }

    @JvmStatic
    fun reinitFeiShuFromStorage() {
        handlerSnapshot(Channel.FEISHU)?.reinitFromStorage()
    }

    @JvmStatic
    fun reinitLarkFromStorage() {
        handlerSnapshot(Channel.LARK)?.reinitFromStorage()
    }

    @JvmStatic
    fun reinitQQFromStorage() {
        handlerSnapshot(Channel.QQ)?.reinitFromStorage()
    }

    @JvmStatic
    fun reinitDiscordFromStorage() {
        handlerSnapshot(Channel.DISCORD)?.reinitFromStorage()
    }

    @JvmStatic
    fun reinitTelegramFromStorage() {
        handlerSnapshot(Channel.TELEGRAM)?.reinitFromStorage()
    }

    private fun markPendingMqttReinit(reason: String) {
        synchronized(lock) {
            pendingMqttReinit = true
        }
    }

    @JvmStatic
    fun reinitMqttFromStorage() {
        val mqttHandler = synchronized(lock) {
            handlers[Channel.MQTT].also { handler ->
                if (handler == null) {
                    pendingMqttReinit = true
                } else {
                    pendingMqttReinit = false
                }
            }
        }
        if (mqttHandler == null) {
            return
        }
        mqttHandler.reinitFromStorage()
    }

    internal fun resetForTest() {
        synchronized(lock) {
            handlers.clear()
            messageListener = null
            pendingMqttReinit = false
        }
    }

    internal fun putHandlerForTest(channel: Channel, handler: ChannelHandler) {
        synchronized(lock) {
            handlers[channel] = handler
        }
    }

    internal fun applyPendingMqttReinitForTest() {
        val mqttHandler = synchronized(lock) {
            if (!pendingMqttReinit) return
            pendingMqttReinit = false
            handlers[Channel.MQTT]
        }
        mqttHandler?.reinitFromStorage()
    }

    @JvmStatic
    fun disconnectAll() {
        handlersSnapshot().forEach { (channel, handler) ->
            if (handler.isConnected()) {
                handler.disconnect()
            }
        }
    }

    @JvmStatic
    fun sendMessage(channel: Channel, content: String, messageID: String) {
        val trimmedContent = content.trim('\n', '\r')
        if (trimmedContent.isBlank()) {
            XLog.w(TAG, "sendMessage 跳过空消息 [${channel.displayName}]")
            return
        }
        handlerSnapshot(channel)?.sendMessage(trimmedContent, messageID)
    }

    @JvmStatic
    fun sendImage(channel: Channel, imageBytes: ByteArray, messageID: String) {
        handlerSnapshot(channel)?.sendImage(imageBytes, messageID)
    }

    @JvmStatic
    fun sendFile(channel: Channel, file: java.io.File, messageID: String) {
        handlerSnapshot(channel)?.sendFile(file, messageID)
    }

    @JvmStatic
    fun onTaskComplete(
        channel:     Channel,
        taskId:      String,
        taskStatus:  String,
        finalReply:  String,
        callTrace:   List<com.apk.claw.android.log.LangfuseEventEnvelope>,
        totalTokens: Int = 0
    ) {
        handlerSnapshot(channel)?.onTaskComplete(taskId, taskStatus, finalReply, callTrace, totalTokens)
    }

    /**
     * 供各 ChannelHandler 内部调用，将收到的消息分发给注册的监听器。
     */
    @JvmStatic
    fun dispatchMessage(
        channel:       Channel,
        message:       String,
        messageID:     String,
        extraMetadata: Map<String, String> = emptyMap(),
    ) {
        listenerSnapshot()?.onMessageReceived(channel, message, messageID, extraMetadata)
    }

    private fun handlersSnapshot(): Map<Channel, ChannelHandler> {
        return synchronized(lock) { handlers.toMap() }
    }

    private fun handlerSnapshot(channel: Channel): ChannelHandler? {
        return synchronized(lock) { handlers[channel] }
    }

    private fun listenerSnapshot(): OnMessageReceivedListener? {
        return synchronized(lock) { messageListener }
    }
}
