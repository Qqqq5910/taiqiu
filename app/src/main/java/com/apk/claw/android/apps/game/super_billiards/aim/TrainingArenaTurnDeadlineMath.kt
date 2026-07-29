package com.apk.claw.android.apps.game.super_billiards.aim

object TrainingArenaTurnDeadlineMath {
    data class Review(
        val elapsedMs: Long,
        val remainingMs: Long,
        val deadlineExceeded: Boolean,
        val allowUnconfirmedFullPowerFallback: Boolean,
    )

    fun review(
        elapsedMs: Long,
        deadlineMs: Long,
    ): Review {
        val safeElapsedMs = elapsedMs.coerceAtLeast(0L)
        val safeDeadlineMs = deadlineMs.coerceAtLeast(0L)
        return Review(
            elapsedMs = safeElapsedMs,
            remainingMs = (safeDeadlineMs - safeElapsedMs).coerceAtLeast(0L),
            deadlineExceeded = safeElapsedMs >= safeDeadlineMs,
            allowUnconfirmedFullPowerFallback = false,
        )
    }
}
