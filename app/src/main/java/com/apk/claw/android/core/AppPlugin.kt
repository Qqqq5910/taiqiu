package com.apk.claw.android.core

import com.apk.claw.android.tool.BaseTool

/**
 * 应用插件接口。
 */
interface AppPlugin {
    /** 应用包名 */
    val appId: String
    /** 应用显示名称 */
    val appName: String
    /** 应用专属系统提示词 */
    val appPrompt: String
    
    /** 获取该应用特有的工具列表 */
    fun getTools(): List<BaseTool>
    
    /** 获取页面检测器 */
    fun getPageDetector(): PageDetector
    
    /** 获取页面语义提取器注册表 */
    fun getPageHandlers(): Map<String, PageHandler>
}
