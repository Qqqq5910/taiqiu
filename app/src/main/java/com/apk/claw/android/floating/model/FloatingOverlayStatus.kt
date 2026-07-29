package com.apk.claw.android.floating.model

enum class FloatingOverlayStatus {
    IDLE,
    RUNNING,
    SUCCESS,
    ERROR,
    WARNING,
    INFO;

    companion object {
        fun from(value: Any?): FloatingOverlayStatus {
            val normalized = value?.toString()?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.name == normalized } ?: INFO
        }
    }
}
