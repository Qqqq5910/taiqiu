package com.apk.claw.android.assistant.sync

import com.apk.claw.android.channel.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantStateReducerTest {

    @Test
    fun mqttTaskReceived_movesStateToPending_andStoresTaskContext() {
        val initial = AssistantSyncState.initial()

        val result = AssistantStateReducer.reduce(
            initial,
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "打开抖音并开始执行",
                metadata = mapOf("session_id" to "s-1"),
            ),
        )

        assertEquals(AssistantExecutionState.PENDING, result.executionState)
        assertEquals("task-1", result.activeTaskId)
        assertEquals("打开抖音并开始执行", result.lastUserQuery)
        assertEquals(AssistantDisplayState.BubbleOnly, result.displayState)
        assertEquals(AssistantBadgeStatus.RUNNING, result.badgeStatus)
    }

    @Test
    fun taskStarted_movesPendingTaskToRunning() {
        val pending = AssistantStateReducer.reduce(
            AssistantSyncState.initial(),
            AssistantDomainEvent.MqttTaskReceived(
                taskId = "task-1",
                channel = Channel.MQTT,
                query = "打开抖音并开始执行",
                metadata = emptyMap(),
            ),
        )

        val result = AssistantStateReducer.reduce(
            pending,
            AssistantDomainEvent.TaskStarted(
                taskId = "task-1",
                channel = Channel.MQTT,
            ),
        )

        assertEquals(AssistantExecutionState.RUNNING, result.executionState)
        assertEquals(Channel.MQTT, result.activeChannel)
        assertEquals("task-1", result.activeTaskId)
    }

    @Test
    fun panelDismissed_keepsExecutionStateWhileCollapsingUi() {
        val runningExpanded = AssistantSyncState.initial().copy(
            executionState = AssistantExecutionState.RUNNING,
            activeTaskId = "task-1",
            displayState = AssistantDisplayState.PanelExpanded(AssistantPanelType.RUNNING),
            badgeStatus = AssistantBadgeStatus.RUNNING,
        )

        val result = AssistantStateReducer.reduce(
            runningExpanded,
            AssistantDomainEvent.UiPanelDismissed,
        )

        assertEquals(AssistantExecutionState.RUNNING, result.executionState)
        assertEquals("task-1", result.activeTaskId)
        assertEquals(AssistantDisplayState.BubbleOnly, result.displayState)
    }

    @Test
    fun taskFailed_expandsErrorPanel_andStoresError() {
        val running = AssistantSyncState.initial().copy(
            executionState = AssistantExecutionState.RUNNING,
            activeTaskId = "task-1",
            displayState = AssistantDisplayState.BubbleOnly,
            badgeStatus = AssistantBadgeStatus.RUNNING,
        )

        val result = AssistantStateReducer.reduce(
            running,
            AssistantDomainEvent.TaskFailed(
                taskId = "task-1",
                error = "网络超时",
            ),
        )

        assertEquals(AssistantExecutionState.ERROR, result.executionState)
        assertEquals("网络超时", result.lastError)
        assertEquals(AssistantBadgeStatus.ERROR, result.badgeStatus)
        assertEquals(AssistantDisplayState.PanelExpanded(AssistantPanelType.ERROR), result.displayState)
    }

    @Test
    fun cancelRequest_thenTaskCancelled_clearsActiveTaskConsistently() {
        val running = AssistantSyncState.initial().copy(
            executionState = AssistantExecutionState.RUNNING,
            activeTaskId = "task-1",
            activeChannel = Channel.MQTT,
            displayState = AssistantDisplayState.PanelExpanded(AssistantPanelType.RUNNING),
            badgeStatus = AssistantBadgeStatus.RUNNING,
        )

        val cancelling = AssistantStateReducer.reduce(
            running,
            AssistantDomainEvent.MqttCancelRequested(taskId = "task-1"),
        )
        val cancelled = AssistantStateReducer.reduce(
            cancelling,
            AssistantDomainEvent.TaskCancelled(taskId = "task-1"),
        )

        assertEquals(AssistantExecutionState.IDLE, cancelled.executionState)
        assertNull(cancelled.activeTaskId)
        assertNull(cancelled.activeChannel)
        assertEquals(AssistantBadgeStatus.IDLE, cancelled.badgeStatus)
        assertEquals(AssistantDisplayState.BubbleOnly, cancelled.displayState)
    }
}
