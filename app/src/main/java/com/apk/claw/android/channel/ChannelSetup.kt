package com.apk.claw.android.channel

import com.apk.claw.android.utils.KVUtils

/**
 * 通道初始化与消息路由。
 * 负责读取本地配置初始化各通道，并将收到的消息分发给中间层入口。
 */
class ChannelSetup(
    private val onTaskRequested: (channel: Channel, message: String, messageId: String, extraMetadata: Map<String, String>) -> Unit,
) {

    fun setup() {
        ChannelManager.init(
            dingtalkAppKey = KVUtils.getDingtalkAppKey().ifEmpty { null },
            dingtalkAppSecret = KVUtils.getDingtalkAppSecret().ifEmpty { null },
            feishuAppId = KVUtils.getFeishuAppId().ifEmpty { null },
            feishuAppSecret = KVUtils.getFeishuAppSecret().ifEmpty { null },
            larkAppId = KVUtils.getLarkAppId().ifEmpty { null },
            larkAppSecret = KVUtils.getLarkAppSecret().ifEmpty { null },
            qqAppId = KVUtils.getQqAppId().ifEmpty { null },
            qqAppSecret = KVUtils.getQqAppSecret().ifEmpty { null },
            discordBotToken = KVUtils.getDiscordBotToken().ifEmpty { null },
            telegramBotToken = KVUtils.getTelegramBotToken().ifEmpty { null }
        )
        ChannelManager.setOnMessageReceivedListener(object : ChannelManager.OnMessageReceivedListener {
            override fun onMessageReceived(
                channel: Channel,
                message: String,
                messageID: String,
                extraMetadata: Map<String, String>,
            ) {
                onTaskRequested(channel, message, messageID, extraMetadata)
            }
        })
    }
}
