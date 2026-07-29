package com.apk.claw.android.assistant.sync

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FakeAssistantExecutionPortTest {

    @Test
    fun startTask_emitsStartedLoopAndCompletedEventsInOrder() = runTest {
        val port = FakeAssistantExecutionPort()
        val events = mutableListOf<AssistantExecutionEvent>()
        val collector = backgroundScope.launch {
            port.events.take(3).toList(events)
        }

        runCurrent()
        port.dispatch(
            AssistantExecutionCommand.StartTask(
                taskId = "task-1",
                query = "执行测试任务",
                metadata = mapOf("session_id" to "s-1"),
            ),
        )

        collector.join()

        assertEquals(
            listOf(
                AssistantExecutionEvent.TaskStarted(taskId = "task-1"),
                AssistantExecutionEvent.TaskLoopUpdated(taskId = "task-1", round = 1),
                AssistantExecutionEvent.TaskCompleted(
                    taskId = "task-1",
                    finalReply = "fake-complete: 执行测试任务",
                    status = "COMPLETE",
                ),
            ),
            events,
        )
    }

    @Test
    fun cancelTask_emitsCancelledEvent() = runTest {
        val port = FakeAssistantExecutionPort()
        val events = mutableListOf<AssistantExecutionEvent>()
        val collector = backgroundScope.launch {
            port.events.take(1).toList(events)
        }

        runCurrent()
        port.dispatch(AssistantExecutionCommand.CancelTask(taskId = "task-1"))
        collector.join()

        assertEquals(
            listOf(
                AssistantExecutionEvent.TaskCancelled(
                    taskId = "task-1",
                    finalReply = "任务已取消",
                ),
            ),
            events,
        )
    }
}
