package com.apk.claw.android.assistant.sync

import kotlinx.coroutines.flow.SharedFlow

internal interface AssistantExecutionPort {
    val events: SharedFlow<AssistantExecutionEvent>

    fun dispatch(command: AssistantExecutionCommand)
}
