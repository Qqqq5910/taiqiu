package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.channel.mqtt.DeviceIdentity

fun interface DeviceIdProvider {
    fun get(): String

    companion object {
        fun fromSystem(): DeviceIdProvider = DeviceIdProvider { DeviceIdentity.deviceId }
    }
}
