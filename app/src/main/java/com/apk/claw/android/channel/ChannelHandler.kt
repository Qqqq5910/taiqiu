package com.apk.claw.android.channel

/**
 * 各消息通道的统一接口。
 * 每个通道（钉钉、飞书、QQ、Discord、Telegram）各自实现此接口。
 */
interface ConnectionStateAwareChannelHandler {
    fun isConnecting(): Boolean
}

interface ChannelHandler {

    val channel: Channel

    /** 当前通道是否已连接/正在运行 */
    fun isConnected(): Boolean

    fun init()

    fun disconnect()

    fun reinitFromStorage()

    fun sendMessage(content: String, messageID: String)

    fun sendImage(imageBytes: ByteArray, messageID: String)

    fun sendFile(file: java.io.File, messageID: String)

    /**
     * 任务最终状态同步（成功、失败、取消等）。
     * callTrace 为 Langfuse 批量事件列表，可直接封装为 {"batch": [...]} 上传。
     */
    fun onTaskComplete(
        taskId:      String,
        taskStatus:  String,
        finalReply:  String,
        callTrace:   List<com.apk.claw.android.log.LangfuseEventEnvelope>,
        totalTokens: Int = 0
    ) {}
}
