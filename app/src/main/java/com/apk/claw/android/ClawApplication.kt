package com.apk.claw.android

import com.apk.claw.android.agent.DefaultAgentService
import com.apk.claw.android.base.BaseApp
import com.apk.claw.android.channel.ChannelManager
import com.apk.claw.android.service.ForegroundService
import com.apk.claw.android.tool.ToolRegistry
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.utils.XLog
import com.apk.claw.android.v2.integration.login.BackgroundMqttAutoConnector
import com.blankj.utilcode.util.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Application 入口
 */

val appViewModel: AppViewModel by lazy { ClawApplication.appViewModelInstance }
class ClawApplication : BaseApp() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        private const val TAG = "ClawApplication"
        lateinit var instance: ClawApplication
            private set
        lateinit var appViewModelInstance: AppViewModel
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        XLog.setDEBUG(BuildConfig.DEBUG)
        registerNetworkCallback()
        appViewModelInstance = getAppViewModelProvider()[AppViewModel::class.java]
        KVUtils.init(this)
        applyDefaultConfig()
        ToolRegistry.getInstance().registerAllTools(ToolRegistry.DeviceType.MOBILE)
        XLog.e(TAG, "ClawApplication initialized, tools registered: ${ToolRegistry.getInstance().getAllTools().size}")

        // 网络日志输出到文件（调试时设为 true）
        DefaultAgentService.FILE_LOGGING_ENABLED = BuildConfig.DEBUG
        DefaultAgentService.FILE_LOGGING_CACHE_DIR = cacheDir

        // 轻量初始化（主线程）
        appViewModelInstance.initCommon()
        if (!ForegroundService.isRunning()) {
        }

        Thread({
            appViewModelInstance.afterInit()
            if (KVUtils.hasLlmConfig()) {
                appViewModelInstance.initAgent()
            }
        }, "app-async-init").start()
    }

    /**
     * 将 DefaultConfig 中的非空值强制写入 MMKV，每次启动均覆盖。
     * 这样修改 DefaultConfig 后重新编译安装即可生效，无需清除 App 数据。
     * 若某项在 DefaultConfig 中为空字符串，则保留 App 内已保存的值（不清空）。
     */
    private fun applyDefaultConfig() {
        if (DefaultConfig.LLM_API_KEY.isNotEmpty())         KVUtils.setLlmApiKey(DefaultConfig.LLM_API_KEY)
        if (DefaultConfig.LLM_BASE_URL.isNotEmpty())        KVUtils.setLlmBaseUrl(DefaultConfig.LLM_BASE_URL)
        if (DefaultConfig.LLM_MODEL_NAME.isNotEmpty())      KVUtils.setLlmModelName(DefaultConfig.LLM_MODEL_NAME)
        if (DefaultConfig.LLM_SKILL_MODEL_NAME.isNotEmpty()) KVUtils.setSkillModelName(DefaultConfig.LLM_SKILL_MODEL_NAME)
        if (DefaultConfig.FEISHU_APP_ID.isNotEmpty())       KVUtils.setFeishuAppId(DefaultConfig.FEISHU_APP_ID)
        if (DefaultConfig.FEISHU_APP_SECRET.isNotEmpty())   KVUtils.setFeishuAppSecret(DefaultConfig.FEISHU_APP_SECRET)
        if (DefaultConfig.LARK_APP_ID.isNotEmpty())         KVUtils.setLarkAppId(DefaultConfig.LARK_APP_ID)
        if (DefaultConfig.LARK_APP_SECRET.isNotEmpty())     KVUtils.setLarkAppSecret(DefaultConfig.LARK_APP_SECRET)
        if (!KVUtils.isMqttManuallyConfigured()) {
            if (DefaultConfig.MQTT_BROKER_URL.isNotEmpty()) KVUtils.setMqttBrokerUrl(DefaultConfig.MQTT_BROKER_URL)
            if (DefaultMqttConfigPolicy.shouldApplyDefaultCredentials(
                    manualConfigured = KVUtils.isMqttManuallyConfigured(),
                    loginMqttUsername = KVUtils.getLoginMqttUsername(),
                    loginMqttPassword = KVUtils.getLoginMqttPassword(),
                )
            ) {
                if (DefaultConfig.MQTT_USERNAME.isNotEmpty()) KVUtils.setMqttUsername(DefaultConfig.MQTT_USERNAME)
                if (DefaultConfig.MQTT_PASSWORD.isNotEmpty()) KVUtils.setMqttPassword(DefaultConfig.MQTT_PASSWORD)
            }
        }
    }

    private var networkListener: NetworkUtils.OnNetworkStatusChangedListener? = null

    /**
     * 监听网络恢复，自动重新初始化通道。
     * 解决开机自启动时无网络导致通道初始化失败的问题，以及运行中断网恢复后通道重连。
     */
    private fun registerNetworkCallback() {
        networkListener = object : NetworkUtils.OnNetworkStatusChangedListener {
            override fun onConnected(networkType: NetworkUtils.NetworkType?) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (KVUtils.hasLlmConfig()) {
                        BackgroundMqttAutoConnector.connectIfLoginSessionReady(
                            scope = applicationScope,
                            reason = "network_connected",
                            connectFreshSession = false,
                        )
                        ChannelManager.ensureMqttConnectedIfEligible("network_connected")
                    }
                }, 2000)
            }

            override fun onDisconnected() {
                XLog.w(TAG, "网络断开")
            }
        }
        NetworkUtils.registerNetworkStatusChangedListener(networkListener)
    }

}
