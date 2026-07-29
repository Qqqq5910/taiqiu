package com.apk.claw.android

import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apk.claw.android.agent.AgentConfig
import com.apk.claw.android.assistant.sync.AssistantDomainEvent
import com.apk.claw.android.assistant.sync.AssistantOutboundPublisher
import com.apk.claw.android.assistant.sync.AssistantSyncCoordinator
import com.apk.claw.android.assistant.sync.AssistantTaskIngress
import com.apk.claw.android.assistant.sync.TaskOrchestratorExecutionPort
import com.apk.claw.android.channel.Channel
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.channel.ChannelSetup
import com.apk.claw.android.floating.floatingx.FloatingOverlayBridge
import com.apk.claw.android.floating.floatingx.FloatingXOverlayManager
import com.apk.claw.android.floating.publish.DouYinPublishTaskOverlayStage
import com.apk.claw.android.floating.publish.PublishTaskOverlayPayload
import com.apk.claw.android.floating.publish.PublishTaskOverlayPresenter
import com.apk.claw.android.service.ForegroundService
import com.apk.claw.android.server.ConfigServerManager
import com.apk.claw.android.service.KeepAliveJobService
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.utils.XLog
import kotlinx.coroutines.launch

import com.apk.claw.android.model.DownloadProgressEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine

class AppViewModel : ViewModel() {

    companion object {
        private const val TAG = "AppViewModel"
    }

    // 方案三：使用 SharedFlow 提供无损、生命周期绑定的实时下载进度事件
    private val _downloadProgressFlow = MutableSharedFlow<DownloadProgressEvent>(replay = 0)
    val downloadProgressFlow: SharedFlow<DownloadProgressEvent> = _downloadProgressFlow.asSharedFlow()

    /**
     * 发射下载进度更新（供底层 Tool 调用）
     */
    suspend fun emitDownloadProgress(event: DownloadProgressEvent) {
        _downloadProgressFlow.emit(event)
    }

    private var wakeLock: PowerManager.WakeLock? = null

    private var _commonInitialized = false

    val taskOrchestrator = TaskOrchestrator(
        agentConfigProvider = { getAgentConfig() },
        onTaskFinished = { /* 刷新 */ }
    )

    private val taskOrchestratorExecutionPort = TaskOrchestratorExecutionPort(
        taskOrchestrator = taskOrchestrator,
        onCancelDispatched = ::cancelFloatingOverlayInteractionAndResetToIdle,
    )

    internal val assistantSyncCoordinator = AssistantSyncCoordinator(
        executionPort = taskOrchestratorExecutionPort,
        scope = viewModelScope,
    )

    private val assistantTaskIngress = AssistantTaskIngress(
        accessibilityChecker = { true },
        noAccessibilityMessageProvider = {
            ClawApplication.instance.getString(R.string.channel_msg_no_accessibility)
        },
        busyMessageProvider = {
            ClawApplication.instance.getString(R.string.channel_msg_task_in_progress)
        },
        replySink = { channel, content, messageId ->
            ChannelManager.sendMessage(channel, content, messageId)
        },
        eventSink = assistantSyncCoordinator::dispatch,
    )

    private val channelSetup = ChannelSetup(
        onTaskRequested = { channel, message, messageId, extraMetadata ->
            assistantTaskIngress.onTaskRequested(
                channel = channel,
                message = message,
                messageId = messageId,
                extraMetadata = extraMetadata,
            )
        },
    )

    val inProgressTaskMessageId: String get() = taskOrchestrator.inProgressTaskMessageId
    val inProgressTaskChannel: Channel? get() = taskOrchestrator.inProgressTaskChannel

    init {
        taskOrchestrator.executionEventSink = taskOrchestratorExecutionPort::emit
        TaskOrchestrator.cancelCallback = { taskId ->
            assistantSyncCoordinator.dispatch(
                AssistantDomainEvent.MqttCancelRequested(
                    taskId = taskId ?: taskOrchestrator.inProgressTaskMessageId,
                ),
            )
        }
        viewModelScope.launch {
            assistantSyncCoordinator.outbound.collect { envelope ->
                AssistantOutboundPublisher.publish(envelope)
            }
        }
        viewModelScope.launch {
            downloadProgressFlow.collect { event ->
            }
        }
    }

    fun init() {
        initCommon()
        initAgent()
    }

    fun initCommon() {
        if (_commonInitialized) return
        _commonInitialized = true
    }

    fun initAgent() {
        if (!KVUtils.hasLlmConfig()) return
        taskOrchestrator.initAgent()
    }

    fun getAgentConfig(): AgentConfig {
        return AgentConfig.Builder()
            .apiKey(KVUtils.getLlmApiKey())
            .baseUrl(KVUtils.getLlmBaseUrl())
            .modelName(KVUtils.getLlmModelName())
            .temperature(0.1)
            .maxIterations(80)
            .thinkingEffort("minimal") // 主 Agent 也禁用推理模式，追求响应速度
            .build()
    }

    /**
     * 技能 Agent 配置（用于 scroll_until 等高频轻量工具）：
     * - 可通过独立的技能模型配置覆盖；未配置时复用云侧下发的主模型
     * - thinking 强制关闭（减少输出 token，降低延迟）
     * - temperature = 0.0（最大确定性）
     * API Key 和 Base URL 复用主 Agent 配置。
     */
    fun getSkillAgentConfig(): AgentConfig {
        return AgentConfig.Builder()
            .apiKey(KVUtils.getLlmApiKey())
            .baseUrl(KVUtils.getLlmBaseUrl())
            .modelName(KVUtils.getSkillModelName().ifBlank { KVUtils.getLlmModelName() })
            .temperature(0.0)
            .thinkingEffort("minimal")
            .build()
    }

    fun updateAgentConfig(): Boolean = taskOrchestrator.updateAgentConfig()

    fun afterInit() {
        acquireScreenWakeLock()
        KeepAliveJobService.schedule(ClawApplication.instance)
        ConfigServerManager.autoStartIfNeeded(ClawApplication.instance)
        showFloatingOverlayBubbleIfPermitted()
        channelSetup.setup()
    }

    fun showFloatingOverlayBubbleIfPermitted() {
        val app = ClawApplication.instance
        if (!Settings.canDrawOverlays(app)) return
        if (FloatingXOverlayManager.isShowing()) return

        val showBubble = {
            runCatching {
                FloatingXOverlayManager.show(
                    app,
                    PublishTaskOverlayPresenter.present(
                        overlayId = "persistent_assistant_bubble",
                        stage = DouYinPublishTaskOverlayStage.SILENT_INTRO,
                        payload = PublishTaskOverlayPayload(),
                    ).copy(initiallyExpanded = false),
                )
            }.onFailure { error ->
                XLog.e(TAG, "Failed to show persistent floating bubble", error)
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            showBubble()
        } else {
            Handler(Looper.getMainLooper()).post { showBubble() }
        }
    }

    /**
     * 获取亮屏锁，防止息屏后无障碍服务无法操作
     */
    private fun acquireScreenWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = ClawApplication.instance.getSystemService(android.content.Context.POWER_SERVICE) as? PowerManager
            ?: return
        wakeLock = pm.newWakeLock(
            PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "ApkClaw::ScreenWakeLock"
        ).apply {
            acquire()
        }
    }

    /**
     * 释放亮屏锁
     */
    private fun releaseScreenWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        wakeLock = null
    }

    fun isTaskRunning(): Boolean = taskOrchestrator.isTaskRunning()

    fun cancelCurrentTask() {
        cancelFloatingOverlayInteractionAndResetToIdle()
        taskOrchestrator.cancelCurrentTask()
    }

    private fun cancelFloatingOverlayInteractionAndResetToIdle() {
        kotlinx.coroutines.runBlocking {
            FloatingOverlayBridge.cancelAll()
        }
        resetFloatingOverlayToIdle()
    }

    private fun resetFloatingOverlayToIdle() {
        val resetOverlayToIdle = {
            runCatching {
                FloatingXOverlayManager.resetToIdle()
            }.onFailure { error ->
                XLog.e(TAG, "Failed to reset floating overlay to idle after task cancel", error)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            resetOverlayToIdle()
        } else {
            Handler(Looper.getMainLooper()).post { resetOverlayToIdle() }
        }
    }

    fun startNewTask(channel: Channel, task: String, messageID: String) =
        taskOrchestrator.startNewTask(channel, task, messageID)

    private fun trySendScreenshot(channel: Channel, filePath: String, messageID: String) {
        try {
            val file = java.io.File(filePath)
            if (!file.exists()) {
                XLog.w(TAG, "截图文件不存在: $filePath")
                return
            }
            val imageBytes = file.readBytes()
            ChannelManager.sendImage(channel, imageBytes, messageID)
        } catch (e: Exception) {
            XLog.e(TAG, "发送截图失败", e)
        }
    }
}
