package com.apk.claw.android.channel.lark

import com.apk.claw.android.channel.Channel
import com.apk.claw.android.channel.ChannelHandler
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.utils.XLog
import com.lark.oapi.core.utils.Jsons
import com.lark.oapi.event.EventDispatcher
import com.lark.oapi.service.im.ImService
import com.lark.oapi.service.im.v1.model.CreateImageReq
import com.lark.oapi.service.im.v1.model.CreateImageReqBody
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1
import com.lark.oapi.service.im.v1.model.ReplyMessageReq
import com.lark.oapi.service.im.v1.model.ReplyMessageReqBody
import com.lark.oapi.ws.Client as LarkWsClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Lark (国际版飞书) 通道处理器
 *
 * 与飞书通道的区别：API 域名为 open.larksuite.com（国际站）。
 * 在 Lark 开放平台 (https://open.larksuite.com/app) 创建自建应用后，
 * 填入对应 App ID / App Secret 即可使用。
 */
class LarkChannelHandler(
    private val scope: CoroutineScope,
    private var appId: String,
    private var appSecret: String,
) : ChannelHandler {

    override val channel = Channel.LARK

    private var apiClient: com.lark.oapi.Client? = null
    private var wsClient: LarkWsClient? = null

    @Volatile
    private var lastMessageId: String? = null

    private val eventHandler: EventDispatcher by lazy {
        EventDispatcher.newBuilder("", "")
            .onP2MessageReceiveV1(object : ImService.P2MessageReceiveV1Handler() {
                override fun handle(event: P2MessageReceiveV1) {
                    try {

                        val messageId = event.event.message.messageId
                        val messageType = event.event.message.messageType
                        val createTime = event.event.message.createTime

                        val fiveMinutesInMillis = 5 * 60 * 1000
                        val currentTime = System.currentTimeMillis()
                        if (createTime != null && (currentTime - createTime.toLong() > fiveMinutesInMillis)) {
                            return
                        }

                        if ("text" == messageType) {
                            val rawContent = event.event.message.content
                            val text = try {
                                JSONObject(rawContent).optString("text", "")
                            } catch (e: Exception) {
                                rawContent
                            }
                            lastMessageId = messageId
                            ChannelManager.dispatchMessage(channel, text, messageId)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            })
            .build()
    }

    override fun isConnected(): Boolean = wsClient != null

    override fun init() {
        if (appId.isEmpty() || appSecret.isEmpty()) {
            XLog.w(TAG, "Lark AppId/AppSecret 未配置，Lark 通道将不可用")
            return
        }

        apiClient = com.lark.oapi.Client.newBuilder(appId, appSecret)
            .openBaseUrl(LARK_BASE_URL)
            .build()

        wsClient = LarkWsClient.Builder(appId, appSecret)
            .domain(LARK_BASE_URL)
            .eventHandler(eventHandler)
            .build()

        scope.launch {
            try {
                wsClient?.start()
            } catch (e: Exception) {
                XLog.e(TAG, "Lark WebSocket 客户端启动失败", e)
            }
        }
    }

    override fun disconnect() {
        val oldWsClient = wsClient ?: return
        wsClient = null
        apiClient = null
        lastMessageId = null

        try {
            val autoReconnectField = oldWsClient.javaClass.getDeclaredField("autoReconnect")
            autoReconnectField.isAccessible = true
            autoReconnectField.set(oldWsClient, false)
        } catch (e: Exception) {
            XLog.w(TAG, "Lark: 禁用自动重连失败(字段可能已变更)", e)
        }

        try {
            val disconnectMethod = oldWsClient.javaClass.getDeclaredMethod("disconnect")
            disconnectMethod.isAccessible = true
            disconnectMethod.invoke(oldWsClient)
        } catch (e: Exception) {
            XLog.w(TAG, "Lark: 调用 disconnect 失败(方法可能已变更)", e)
        }

        try {
            val executorField = oldWsClient.javaClass.getDeclaredField("executor")
            executorField.isAccessible = true
            val executor = executorField.get(oldWsClient) as? java.util.concurrent.ExecutorService
            executor?.shutdownNow()
        } catch (e: Exception) {
            XLog.w(TAG, "Lark: 关闭线程池失败(字段可能已变更)", e)
        }

    }

    override fun reinitFromStorage() {
        disconnect()
        appId = KVUtils.getLarkAppId()
        appSecret = KVUtils.getLarkAppSecret()
        init()
    }

    override fun sendMessage(content: String, messageID: String) {
        val client = apiClient
        if (client == null) {
            XLog.w(TAG, "Lark 回复失败：客户端未初始化")
            return
        }

        scope.launch {
            try {
                val isMarkdown = containsMarkdown(content)
                val msgType = if (isMarkdown) "post" else "text"
                val jsonContent = if (isMarkdown) buildPostJson(content) else buildTextJson(content)

                val resp = client.im().message().reply(
                    ReplyMessageReq.newBuilder()
                        .messageId(messageID)
                        .replyMessageReqBody(
                            ReplyMessageReqBody.newBuilder()
                                .msgType(msgType)
                                .content(jsonContent)
                                .build()
                        )
                        .build()
                )
            } catch (e: Exception) {
                XLog.e(TAG, "Lark 回复失败", e)
            }
        }
    }

    override fun sendImage(imageBytes: ByteArray, messageID: String) {
        scope.launch {
            try {
                val imageKey = uploadImage(imageBytes)
                if (imageKey != null) {
                    replyImage(imageKey, messageID)
                } else {
                    XLog.e(TAG, "Lark 图片上传失败，imageKey 为空")
                }
            } catch (e: Exception) {
                XLog.e(TAG, "Lark 发送图片失败", e)
            }
        }
    }

    override fun sendFile(file: File, messageID: String) {
        val client = apiClient
        if (client == null) {
            XLog.w(TAG, "Lark 发送文件失败：客户端未初始化")
            return
        }

        scope.launch {
            try {
                val isImage = file.name.let {
                    it.endsWith(".png", true) || it.endsWith(".jpg", true)
                            || it.endsWith(".jpeg", true) || it.endsWith(".gif", true)
                            || it.endsWith(".bmp", true)
                }

                if (isImage) {
                    val uploadResp = client.im().image().create(
                        CreateImageReq.newBuilder()
                            .createImageReqBody(
                                CreateImageReqBody.newBuilder()
                                    .imageType("message")
                                    .image(file)
                                    .build()
                            )
                            .build()
                    )
                    if (uploadResp.success()) {
                        val content = JSONObject().put("image_key", uploadResp.data.imageKey).toString()
                        client.im().message().reply(
                            ReplyMessageReq.newBuilder()
                                .messageId(messageID)
                                .replyMessageReqBody(
                                    ReplyMessageReqBody.newBuilder()
                                        .msgType("image")
                                        .content(content)
                                        .build()
                                )
                                .build()
                        )
                    } else {
                        XLog.e(TAG, "Lark 图片上传失败: code=${uploadResp.code}, msg=${uploadResp.msg}")
                    }
                } else {
                    val uploadResp = client.im().file().create(
                        com.lark.oapi.service.im.v1.model.CreateFileReq.newBuilder()
                            .createFileReqBody(
                                com.lark.oapi.service.im.v1.model.CreateFileReqBody.newBuilder()
                                    .fileType("stream")
                                    .fileName(file.name)
                                    .file(file)
                                    .build()
                            )
                            .build()
                    )
                    if (uploadResp.success()) {
                        val content = JSONObject().put("file_key", uploadResp.data.fileKey).toString()
                        client.im().message().reply(
                            ReplyMessageReq.newBuilder()
                                .messageId(messageID)
                                .replyMessageReqBody(
                                    ReplyMessageReqBody.newBuilder()
                                        .msgType("file")
                                        .content(content)
                                        .build()
                                )
                                .build()
                        )
                    } else {
                        XLog.e(TAG, "Lark 文件上传失败: code=${uploadResp.code}, msg=${uploadResp.msg}")
                    }
                }
            } catch (e: Exception) {
                XLog.e(TAG, "Lark 发送文件失败", e)
            }
        }
    }

    // ---------- 内部工具方法 ----------

    private fun uploadImage(imageBytes: ByteArray): String? {
        val client = apiClient ?: return null
        val tempFile = File.createTempFile("lark_img_", ".png").apply {
            writeBytes(imageBytes)
            deleteOnExit()
        }
        return try {
            val resp = client.im().image().create(
                CreateImageReq.newBuilder()
                    .createImageReqBody(
                        CreateImageReqBody.newBuilder()
                            .imageType("message")
                            .image(tempFile)
                            .build()
                    )
                    .build()
            )
            if (resp.success()) {
                resp.data.imageKey
            } else {
                XLog.e(TAG, "Lark 图片上传失败: code=${resp.code}, msg=${resp.msg}")
                null
            }
        } catch (e: Exception) {
            XLog.e(TAG, "Lark 图片上传异常", e)
            null
        } finally {
            tempFile.delete()
        }
    }

    private fun replyImage(imageKey: String, messageID: String) {
        val client = apiClient
        if (client == null) {
            XLog.w(TAG, "Lark 图片回复失败：客户端未初始化")
            return
        }
        scope.launch {
            try {
                val content = JSONObject().put("image_key", imageKey).toString()
                val resp = client.im().message().reply(
                    ReplyMessageReq.newBuilder()
                        .messageId(messageID)
                        .replyMessageReqBody(
                            ReplyMessageReqBody.newBuilder()
                                .msgType("image")
                                .content(content)
                                .build()
                        )
                        .build()
                )
            } catch (e: Exception) {
                XLog.e(TAG, "Lark 图片回复失败", e)
            }
        }
    }

    private val markdownPatterns = listOf(
        Regex("""\*\*.+?\*\*"""),
        Regex("""^#{1,6}\s""", RegexOption.MULTILINE),
        Regex("""```"""),
        Regex("""\[.+?]\(.+?\)"""),
        Regex("""^\|.+\|.+\|""", RegexOption.MULTILINE),
        Regex("""~~.+?~~"""),
        Regex("""^>\s""", RegexOption.MULTILINE),
        Regex("""^- \[[ x]]""", RegexOption.MULTILINE),
    )

    private fun containsMarkdown(text: String): Boolean =
        markdownPatterns.any { it.containsMatchIn(text) }

    private fun buildPostJson(content: String): String {
        val postContent = org.json.JSONArray().apply {
            put(org.json.JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "md")
                    put("text", content)
                })
            })
        }
        return JSONObject().apply {
            put("en_us", JSONObject().apply {
                put("content", postContent)
            })
        }.toString()
    }

    private fun buildTextJson(content: String): String =
        JSONObject().put("text", content).toString()

    companion object {
        private const val TAG = "LarkHandler"
        const val LARK_BASE_URL = "https://open.larksuite.com"
    }
}
