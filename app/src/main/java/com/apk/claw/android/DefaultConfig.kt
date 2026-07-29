package com.apk.claw.android

/**
 * 默认配置项
 *
 * 在这里填写默认值后重新编译，首次安装时会自动写入。
 * 若 App 内已通过设置界面保存过配置，则以 App 内配置为准（不会覆盖）。
 *
 * 留空字符串 "" 表示不设置默认值，仍需在 App 内手动配置。
 */
object DefaultConfig {

    // ==================== LLM 配置 ====================

    /** API Key 可由 local.properties 的 llmApiKey 注入；留空时仍可由 App 内设置或业务服务下发。 */
    const val LLM_API_KEY = BuildConfig.DEFAULT_LLM_API_KEY

    /** 动态下发 API Key 的 AES-GCM 共享密钥；临时写死，后续应改为安全预置。 */
    const val LLM_KEY_ENCRYPTION_SECRET = "I9rAsbOrEJ1XCnFH-W0Bv-2azdEhR_VMhiAyCsjPNFM"

    /**
     * Base URL
     * OpenAI 官方：https://api.openai.com/v1
     * 火山引擎：  https://ark.cn-beijing.volces.com/api/v3
     * 豆包：      https://ark.cn-beijing.volces.com/api/v3
     * gpt-5.5： https://api.yuanliapi.com/v1
     */
    const val LLM_BASE_URL = "https://api.yuanliapi.com/v1"

    /**
     * 主 Agent 默认模型。
     * 原策略：由业务服务按登录手机号动态下发；当前小游戏视觉实验默认使用已验证支持图片输入的 gpt-5.5。
     */
    const val LLM_MODEL_NAME = "gpt-5.5"

    /**
     * 技能 Agent 默认模型。
     * 原策略：为空时运行时复用云侧下发的主模型；当前小游戏视觉实验默认使用已验证支持图片输入的 gpt-5.5。
     */
    const val LLM_SKILL_MODEL_NAME = "gpt-5.5"

    // ==================== 飞书配置 ====================

    /** 飞书自建应用的 App ID（格式：cli_xxxxxxxxxx） */
    const val FEISHU_APP_ID = ""

    /** 飞书自建应用的 App Secret */
    const val FEISHU_APP_SECRET = ""

    // ==================== Lark（国际版飞书）配置 ====================

    /**
     * Lark 自建应用的 App ID
     * 在 https://open.larksuite.com/app 创建应用后填写
     */
    // swarmclaw ZG265
    // const val LARK_APP_ID = ""
    // const val LARK_APP_SECRET = ""

    // const val MQTT_USERNAME = "SwarmClaw_ZG265"
    // const val MQTT_PASSWORD = "SwarmClaw_ZG265"

    // swarmclaw ZG266
//    const val LARK_APP_ID = ""
//    const val LARK_APP_SECRET = ""
     const val LARK_APP_ID = ""
     const val LARK_APP_SECRET = ""

    const val MQTT_USERNAME = "SwarmClaw_ZG266"
    const val MQTT_PASSWORD = "SwarmClaw_ZG266"

    // swarmclaw geo
    // const val LARK_APP_ID = ""
    // const val LARK_APP_SECRET = ""

    // const val MQTT_USERNAME = "SwarmClaw_GEO"
    // const val MQTT_PASSWORD = "SwarmClaw_GEO"
    // ==================== MQTT 云端配置 ====================


    // swarmclaw SwarmClaw_ZG324
    // const val LARK_APP_ID = ""
    // const val LARK_APP_SECRET = ""
    
    // const val MQTT_USERNAME = "SwarmClaw_ZG324"
    // const val MQTT_PASSWORD = "SwarmClaw_ZG324"

    /**
     * MQTT Broker 地址，格式：tcp://host:1883 或 ssl://host:8883
     * 示例：tcp://192.168.1.100:1883
     * 留空则在 App 内手动配置。
     */
    // const val MQTT_BROKER_URL = "tcp://192.168.5.238:1883"
    const val MQTT_BROKER_URL = "tcp://lb-i73myh8h-5ha32uy6ep1olitw.clb.sh-tencentclb.com:1883"

    // ==================== 业务 API 配置 ====================

    /** 短信认证与业务接口默认 Base URL */
    const val BUSINESS_API_BASE_URL = "https://agent-server.videoplus.cc"

    /** 调试环境短信发送是否默认强制走服务端 mock */
    const val SMS_FORCE_MOCK_BY_DEFAULT = false

    /** Assistant overlay 真机定位日志开关 */
    const val ASSISTANT_OVERLAY_TRACE_ENABLED = true
}
