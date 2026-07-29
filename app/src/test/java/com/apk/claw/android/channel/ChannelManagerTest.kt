package com.apk.claw.android.channel

import com.apk.claw.android.utils.XLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ChannelManagerTest {

    @Before
    fun setUp() {
        XLog.setDEBUG(false)
    }

    @After
    fun tearDown() {
        ChannelManager.resetForTest()
    }

    @Test
    fun reinitMqttFromStorage_defersRequest_whenMqttHandlerIsNotInitializedYet() {
        ChannelManager.resetForTest()

        ChannelManager.reinitMqttFromStorage()
        val mqttHandler = FakeChannelHandler(Channel.MQTT)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)
        ChannelManager.applyPendingMqttReinitForTest()

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun reinitMqttFromStorage_reinitializesImmediately_whenMqttHandlerExists() {
        ChannelManager.resetForTest()
        val mqttHandler = FakeChannelHandler(Channel.MQTT)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)

        ChannelManager.reinitMqttFromStorage()

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun ensureMqttConnectedIfEligible_defersRequest_whenMqttHandlerIsNotInitializedYet() {
        ChannelManager.resetForTest()

        ChannelManager.ensureMqttConnectedIfEligible("test_not_initialized")
        val mqttHandler = FakeChannelHandler(Channel.MQTT)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)
        ChannelManager.applyPendingMqttReinitForTest()

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun ensureMqttConnectedIfEligible_skipsReinit_whenMqttHandlerIsAlreadyConnected() {
        ChannelManager.resetForTest()
        val mqttHandler = FakeChannelHandler(Channel.MQTT, connected = true)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)

        ChannelManager.ensureMqttConnectedIfEligible("test_connected")

        assertEquals(0, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun ensureMqttConnectedIfEligible_reinitializes_whenMqttHandlerIsDisconnected() {
        ChannelManager.resetForTest()
        val mqttHandler = FakeChannelHandler(Channel.MQTT, connected = false)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)

        ChannelManager.ensureMqttConnectedIfEligible("test_disconnected")

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun ensureMqttConnectedIfEligible_skipsReinit_whenMqttHandlerIsConnecting() {
        ChannelManager.resetForTest()
        val mqttHandler = FakeChannelHandler(Channel.MQTT, connected = false, connecting = true)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)

        ChannelManager.ensureMqttConnectedIfEligible("test_connecting")

        assertEquals(0, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun ensureMqttConnectedIfEligible_forceReinitializes_whenMqttHandlerIsAlreadyConnected() {
        ChannelManager.resetForTest()
        val mqttHandler = FakeChannelHandler(Channel.MQTT, connected = true)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)

        ChannelManager.ensureMqttConnectedIfEligible("test_force", forceReconnect = true)

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    @Test
    fun reconnectIfNeeded_defersMqttRequest_whenHandlersAreNotInitializedYet() {
        ChannelManager.resetForTest()

        ChannelManager.reconnectIfNeeded()
        val mqttHandler = FakeChannelHandler(Channel.MQTT)
        ChannelManager.putHandlerForTest(Channel.MQTT, mqttHandler)
        ChannelManager.applyPendingMqttReinitForTest()

        assertEquals(1, mqttHandler.reinitFromStorageCount)
    }

    private class FakeChannelHandler(
        override val channel: Channel,
        private val connected: Boolean = false,
        private val connecting: Boolean = false,
    ) : ChannelHandler, ConnectionStateAwareChannelHandler {
        var reinitFromStorageCount = 0
            private set

        override fun isConnected(): Boolean = connected
        override fun isConnecting(): Boolean = connecting
        override fun init() = Unit
        override fun disconnect() = Unit
        override fun reinitFromStorage() {
            reinitFromStorageCount++
        }
        override fun sendMessage(content: String, messageID: String) = Unit
        override fun sendImage(imageBytes: ByteArray, messageID: String) = Unit
        override fun sendFile(file: java.io.File, messageID: String) = Unit
    }
}
