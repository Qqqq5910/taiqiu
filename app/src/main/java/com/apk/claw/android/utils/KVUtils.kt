package com.apk.claw.android.utils

import android.content.Context
import com.apk.claw.android.DefaultConfig
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.tencent.mmkv.MMKV

/**
 * MMKV 键值存储工具类
 *
 * 使用方式：
 *   // 在 Application.onCreate 中初始化
 *   KVUtils.init(context)
 *
 *   // 存取数据
 *   KVUtils.putString("key", "value")
 *   val value = KVUtils.getString("key", "default")
 */
object KVUtils {


    // 钉钉配置
    const val KEY_DINGTALK_APP_KEY = "DEFAULT_DINGTALK_APP_KEY"
    const val KEY_DINGTALK_APP_SECRET = "DEFAULT_DINGTALK_APP_SECRET"
    // 飞书配置
    const val KEY_FEISHU_APP_ID = "DEFAULT_FEISHU_APP_ID"
    const val KEY_FEISHU_APP_SECRET = "DEFAULT_FEISHU_APP_SECRET"
    // Lark（国际版飞书）配置
    const val KEY_LARK_APP_ID = "DEFAULT_LARK_APP_ID"
    const val KEY_LARK_APP_SECRET = "DEFAULT_LARK_APP_SECRET"
    // QQ 机器人配置
    const val KEY_QQ_APP_ID = "DEFAULT_QQ_APP_ID"
    const val KEY_QQ_APP_SECRET = "DEFAULT_QQ_APP_SECRET"
    // Discord 机器人配置
    const val KEY_DISCORD_BOT_TOKEN = "DEFAULT_DISCORD_BOT_TOKEN"
    // Telegram 机器人配置
    const val KEY_TELEGRAM_BOT_TOKEN = "DEFAULT_TELEGRAM_BOT_TOKEN"
    // MQTT 云端配置
    const val KEY_MQTT_BROKER_URL = "KEY_MQTT_BROKER_URL"
    const val KEY_MQTT_USERNAME   = "KEY_MQTT_USERNAME"
    const val KEY_MQTT_PASSWORD   = "KEY_MQTT_PASSWORD"
    const val KEY_MQTT_MANUALLY_CONFIGURED = "KEY_MQTT_MANUALLY_CONFIGURED"
    const val KEY_BUSINESS_API_BASE_URL = "KEY_BUSINESS_API_BASE_URL"
    const val KEY_SMS_FORCE_MOCK = "KEY_SMS_FORCE_MOCK"

    private lateinit var mmkv: MMKV

    private const val DEFAULT_INT = 0
    private const val DEFAULT_LONG = 0L
    private const val DEFAULT_BOOL = false
    private const val DEFAULT_FLOAT = 0f
    private const val DEFAULT_DOUBLE = 0.0

    /**
     * 在 Application.onCreate 中调用初始化
     */
    fun init(context: Context) {
        MMKV.initialize(context)
        mmkv = MMKV.defaultMMKV()
    }

    // ==================== String ====================
    fun putString(key: String, value: String?): Boolean {
        return mmkv.encode(key, value)
    }

    fun getString(key: String, defaultValue: String = ""): String {
        return mmkv.decodeString(key, defaultValue) ?: defaultValue
    }

    // ==================== Int ====================
    fun putInt(key: String, value: Int): Boolean {
        return mmkv.encode(key, value)
    }

    fun getInt(key: String, defaultValue: Int = DEFAULT_INT): Int {
        return mmkv.decodeInt(key, defaultValue)
    }

    // ==================== Long ====================
    fun putLong(key: String, value: Long): Boolean {
        return mmkv.encode(key, value)
    }

    fun getLong(key: String, defaultValue: Long = DEFAULT_LONG): Long {
        return mmkv.decodeLong(key, defaultValue)
    }

    // ==================== Boolean ====================
    fun putBoolean(key: String, value: Boolean): Boolean {
        return mmkv.encode(key, value)
    }

    fun getBoolean(key: String, defaultValue: Boolean = DEFAULT_BOOL): Boolean {
        return mmkv.decodeBool(key, defaultValue)
    }

    // ==================== Float ====================
    fun putFloat(key: String, value: Float): Boolean {
        return mmkv.encode(key, value)
    }

    fun getFloat(key: String, defaultValue: Float = DEFAULT_FLOAT): Float {
        return mmkv.decodeFloat(key, defaultValue)
    }

    // ==================== Double ====================
    fun putDouble(key: String, value: Double): Boolean {
        return mmkv.encode(key, value)
    }

    fun getDouble(key: String, defaultValue: Double = DEFAULT_DOUBLE): Double {
        return mmkv.decodeDouble(key, defaultValue)
    }

    // ==================== Bytes ====================
    fun putBytes(key: String, value: ByteArray?): Boolean {
        return mmkv.encode(key, value)
    }

    fun getBytes(key: String): ByteArray? {
        return mmkv.decodeBytes(key)
    }

    // ==================== 常用操作 ====================
    fun contains(key: String): Boolean {
        return mmkv.containsKey(key)
    }

    fun remove(key: String) {
        mmkv.removeValueForKey(key)
    }

    fun remove(vararg keys: String) {
        mmkv.removeValuesForKeys(keys)
    }

    fun clear() {
        mmkv.clearAll()
    }

    fun getAllKeys(): Array<String> {
        return mmkv.allKeys() ?: emptyArray()
    }

    /**
     * 同步写入磁盘（默认是异步的）
     */
    fun sync() {
        mmkv.sync()
    }


    // ==================== 引导页 ====================
    private const val KEY_GUIDE_SHOWN = "KEY_GUIDE_SHOWN"
    private const val KEY_LOGIN_PHONE = "KEY_LOGIN_PHONE"
    private const val KEY_LOGIN_ACCESS_TOKEN = "KEY_LOGIN_ACCESS_TOKEN"
    private const val KEY_LOGIN_REFRESH_TOKEN = "KEY_LOGIN_REFRESH_TOKEN"
    private const val KEY_LOGIN_TOKEN_TYPE = "KEY_LOGIN_TOKEN_TYPE"
    private const val KEY_LOGIN_EXPIRES_AT_MILLIS = "KEY_LOGIN_EXPIRES_AT_MILLIS"
    private const val KEY_LOGIN_SESSION_ID = "KEY_LOGIN_SESSION_ID"
    private const val KEY_LOGIN_DEVICE_ID = "KEY_LOGIN_DEVICE_ID"
    private const val KEY_LOGIN_USER_ID = "KEY_LOGIN_USER_ID"
    private const val KEY_LOGIN_MQTT_USERNAME = "KEY_LOGIN_MQTT_USERNAME"
    private const val KEY_LOGIN_MQTT_PASSWORD = "KEY_LOGIN_MQTT_PASSWORD"

    fun isGuideShown(): Boolean = getBoolean(KEY_GUIDE_SHOWN, false)

    fun setGuideShown(shown: Boolean) = putBoolean(KEY_GUIDE_SHOWN, shown)

    fun isLoggedIn(): Boolean = readLoginSession()?.accessToken?.isNotBlank() == true
    fun getLoginPhone(): String = getString(KEY_LOGIN_PHONE, "")
    fun getLoginToken(): String = getString(KEY_LOGIN_ACCESS_TOKEN, "")
    fun getLoginUserId(): String = getString(KEY_LOGIN_USER_ID, "")
    fun getLoginRefreshToken(): String = getString(KEY_LOGIN_REFRESH_TOKEN, "")
    fun getLoginTokenType(): String = getString(KEY_LOGIN_TOKEN_TYPE, "")
    fun getLoginExpiresAtMillis(): Long = getLong(KEY_LOGIN_EXPIRES_AT_MILLIS, 0L)
    fun getLoginSessionId(): Long = getLong(KEY_LOGIN_SESSION_ID, 0L)
    fun getLoginDeviceId(): String = getString(KEY_LOGIN_DEVICE_ID, "")
    fun getLoginMqttUsername(): String = getString(KEY_LOGIN_MQTT_USERNAME, "")
    fun getLoginMqttPassword(): String = getString(KEY_LOGIN_MQTT_PASSWORD, "")

    fun saveLoginSession(
        userId: String,
        phone: String,
        accessToken: String,
        refreshToken: String,
        tokenType: String,
        expiresAtMillis: Long,
        sessionId: Long,
        deviceId: String,
        mqttUsername: String,
        mqttPassword: String,
    ) {
        putString(KEY_LOGIN_USER_ID, userId)
        putString(KEY_LOGIN_PHONE, phone)
        putString(KEY_LOGIN_ACCESS_TOKEN, accessToken)
        putString(KEY_LOGIN_REFRESH_TOKEN, refreshToken)
        putString(KEY_LOGIN_TOKEN_TYPE, tokenType)
        putLong(KEY_LOGIN_EXPIRES_AT_MILLIS, expiresAtMillis)
        putLong(KEY_LOGIN_SESSION_ID, sessionId)
        putString(KEY_LOGIN_DEVICE_ID, deviceId)
        putString(KEY_LOGIN_MQTT_USERNAME, mqttUsername)
        putString(KEY_LOGIN_MQTT_PASSWORD, mqttPassword)
        putString(KEY_MQTT_USERNAME, mqttUsername)
        putString(KEY_MQTT_PASSWORD, mqttPassword)
    }

    fun readLoginSession(): LoginSession? {
        val accessToken = getLoginToken()
        if (accessToken.isBlank()) {
            return null
        }
        return LoginSession(
            userId = getLoginUserId(),
            phone = getLoginPhone(),
            accessToken = accessToken,
            refreshToken = getLoginRefreshToken(),
            tokenType = getLoginTokenType(),
            expiresAtMillis = getLoginExpiresAtMillis(),
            sessionId = getLoginSessionId(),
            deviceId = getLoginDeviceId(),
            mqttUsername = getLoginMqttUsername(),
            mqttPassword = getLoginMqttPassword(),
        )
    }

    fun clearLoginSession() {
        val loginMqttUsername = getLoginMqttUsername()
        val loginMqttPassword = getLoginMqttPassword()
        if (loginMqttUsername.isNotBlank() &&
            loginMqttPassword.isNotBlank() &&
            getMqttUsername() == loginMqttUsername &&
            getMqttPassword() == loginMqttPassword
        ) {
            setMqttUsername("")
            setMqttPassword("")
        }
        remove(
            KEY_LOGIN_USER_ID,
            KEY_LOGIN_PHONE,
            KEY_LOGIN_ACCESS_TOKEN,
            KEY_LOGIN_REFRESH_TOKEN,
            KEY_LOGIN_TOKEN_TYPE,
            KEY_LOGIN_EXPIRES_AT_MILLIS,
            KEY_LOGIN_SESSION_ID,
            KEY_LOGIN_DEVICE_ID,
            KEY_LOGIN_MQTT_USERNAME,
            KEY_LOGIN_MQTT_PASSWORD,
            KEY_LLM_API_KEY,
            KEY_LLM_BASE_URL,
            KEY_LLM_MODEL_NAME,
        )
    }

    // ==================== 钉钉配置 ====================
    fun getDingtalkAppKey(): String = getString(KEY_DINGTALK_APP_KEY, "")
    fun setDingtalkAppKey(value: String) = putString(KEY_DINGTALK_APP_KEY, value)
    fun getDingtalkAppSecret(): String = getString(KEY_DINGTALK_APP_SECRET, "")
    fun setDingtalkAppSecret(value: String) = putString(KEY_DINGTALK_APP_SECRET, value)

    // ==================== 飞书配置 ====================
    fun getFeishuAppId(): String = getString(KEY_FEISHU_APP_ID, "")
    fun setFeishuAppId(value: String) = putString(KEY_FEISHU_APP_ID, value)
    fun getFeishuAppSecret(): String = getString(KEY_FEISHU_APP_SECRET, "")
    fun setFeishuAppSecret(value: String) = putString(KEY_FEISHU_APP_SECRET, value)

    // ==================== Lark（国际版飞书）配置 ====================
    fun getLarkAppId(): String = getString(KEY_LARK_APP_ID, "")
    fun setLarkAppId(value: String) = putString(KEY_LARK_APP_ID, value)
    fun getLarkAppSecret(): String = getString(KEY_LARK_APP_SECRET, "")
    fun setLarkAppSecret(value: String) = putString(KEY_LARK_APP_SECRET, value)

    // ==================== QQ 机器人配置 ====================
    fun getQqAppId(): String = getString(KEY_QQ_APP_ID, "")
    fun setQqAppId(value: String) = putString(KEY_QQ_APP_ID, value)
    fun getQqAppSecret(): String = getString(KEY_QQ_APP_SECRET, "")
    fun setQqAppSecret(value: String) = putString(KEY_QQ_APP_SECRET, value)

    // ==================== Discord 机器人配置 ====================
    fun getDiscordBotToken(): String = getString(KEY_DISCORD_BOT_TOKEN, "")
    fun setDiscordBotToken(value: String) = putString(KEY_DISCORD_BOT_TOKEN, value)

    // ==================== Telegram 机器人配置 ====================
    fun getTelegramBotToken(): String = getString(KEY_TELEGRAM_BOT_TOKEN, "")
    fun setTelegramBotToken(value: String) = putString(KEY_TELEGRAM_BOT_TOKEN, value)

    // ==================== 局域网配置服务 ====================
    private const val KEY_CONFIG_SERVER_ENABLED = "KEY_CONFIG_SERVER_ENABLED"
    fun isConfigServerEnabled(): Boolean = getBoolean(KEY_CONFIG_SERVER_ENABLED, false)
    fun setConfigServerEnabled(enabled: Boolean) = putBoolean(KEY_CONFIG_SERVER_ENABLED, enabled)

    private const val KEY_LLM_API_KEY = "KEY_LLM_API_KEY"
    private const val KEY_LLM_BASE_URL = "KEY_LLM_BASE_URL"
    private const val KEY_LLM_MODEL_NAME = "KEY_LLM_MODEL_NAME"
    private const val KEY_LLM_SKILL_MODEL_NAME = "KEY_LLM_SKILL_MODEL_NAME"

    fun getLlmApiKey(): String = getString(KEY_LLM_API_KEY, "")
    fun setLlmApiKey(value: String) = putString(KEY_LLM_API_KEY, value)
    fun getLlmBaseUrl(): String = getString(KEY_LLM_BASE_URL, "")
    fun setLlmBaseUrl(value: String) = putString(KEY_LLM_BASE_URL, value)
    fun getLlmModelName(): String = getString(KEY_LLM_MODEL_NAME, "")
    fun setLlmModelName(value: String) = putString(KEY_LLM_MODEL_NAME, value)

    /** 技能 Agent 专用模型（如 scroll_until 中的轻量视觉分类模型） */
    fun getSkillModelName(): String = getString(KEY_LLM_SKILL_MODEL_NAME, "")
    fun setSkillModelName(value: String) = putString(KEY_LLM_SKILL_MODEL_NAME, value)

    /** 是否已配置 LLM（API Key 非空即视为已配置） */
    fun hasLlmConfig(): Boolean = getLlmApiKey().isNotEmpty()

    // ==================== 业务 API 配置 ====================
    fun getBusinessApiBaseUrl(): String = getString(KEY_BUSINESS_API_BASE_URL, DefaultConfig.BUSINESS_API_BASE_URL)
    fun setBusinessApiBaseUrl(value: String) = putString(KEY_BUSINESS_API_BASE_URL, value)
    fun isSmsForceMockEnabled(): Boolean = getBoolean(KEY_SMS_FORCE_MOCK, DefaultConfig.SMS_FORCE_MOCK_BY_DEFAULT)
    fun setSmsForceMockEnabled(enabled: Boolean) = putBoolean(KEY_SMS_FORCE_MOCK, enabled)

    // ==================== MQTT 云端配置 ====================
    fun getMqttBrokerUrl(): String = getString(KEY_MQTT_BROKER_URL, "")
    fun setMqttBrokerUrl(value: String) = putString(KEY_MQTT_BROKER_URL, value)
    fun getMqttUsername(): String = getString(KEY_MQTT_USERNAME, "")
    fun setMqttUsername(value: String) = putString(KEY_MQTT_USERNAME, value)
    fun getMqttPassword(): String = getString(KEY_MQTT_PASSWORD, "")
    fun setMqttPassword(value: String) = putString(KEY_MQTT_PASSWORD, value)

    /** 是否已通过设置界面手动配置过 MQTT（手动配置后不再被 DefaultConfig 覆盖） */
    fun isMqttManuallyConfigured(): Boolean = getBoolean(KEY_MQTT_MANUALLY_CONFIGURED, false)
    fun setMqttManuallyConfigured(value: Boolean) = putBoolean(KEY_MQTT_MANUALLY_CONFIGURED, value)
}
