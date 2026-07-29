package com.apk.claw.android.channel.mqtt

import org.eclipse.paho.client.mqttv3.logging.Logger
import java.util.ResourceBundle

/**
 * Paho Java MQTT 客户端在 Android release 包中会因 R8 裁剪内部
 * MessageCatalog.properties 而抛出 MissingResourceException。
 * 通过 LoggerFactory.setLogger(className) 注入此 no-op 实现，
 * 完全跳过资源文件加载逻辑。
 *
 * 必须是具名类（非匿名），Paho 通过 Class.forName + newInstance() 反射创建实例。
 * 方法签名须与 Paho 1.2.5 Logger 接口完全匹配（javap 核对）。
 */
class NoOpPahoLogger : Logger {

    override fun initialise(messageCatalog: ResourceBundle?, logContext: String?, resourceName: String?) {}
    override fun setResourceName(logContext: String?) {}
    override fun isLoggable(level: Int) = false

    override fun severe(sc: String?, sm: String?, msg: String?) {}
    override fun severe(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun severe(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun warning(sc: String?, sm: String?, msg: String?) {}
    override fun warning(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun warning(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun info(sc: String?, sm: String?, msg: String?) {}
    override fun info(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun info(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun config(sc: String?, sm: String?, msg: String?) {}
    override fun config(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun config(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun fine(sc: String?, sm: String?, msg: String?) {}
    override fun fine(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun fine(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun finer(sc: String?, sm: String?, msg: String?) {}
    override fun finer(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun finer(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun finest(sc: String?, sm: String?, msg: String?) {}
    override fun finest(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?) {}
    override fun finest(sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun log(level: Int, sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}
    override fun trace(level: Int, sc: String?, sm: String?, msg: String?, inserts: Array<out Any?>?, thrown: Throwable?) {}

    override fun formatMessage(msg: String?, inserts: Array<out Any?>?): String = msg ?: ""

    override fun dumpTrace() {}
}
