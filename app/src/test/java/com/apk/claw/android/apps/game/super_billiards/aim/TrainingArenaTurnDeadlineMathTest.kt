package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingArenaTurnDeadlineMathTest {
    @Test
    fun exceededWallClockNeverAuthorizesBlindFullPowerFallback() {
        val review = TrainingArenaTurnDeadlineMath.review(
            elapsedMs = 9548L,
            deadlineMs = 5000L,
        )

        assertTrue(review.deadlineExceeded)
        assertEquals(0L, review.remainingMs)
        assertFalse(review.allowUnconfirmedFullPowerFallback)
    }
}
