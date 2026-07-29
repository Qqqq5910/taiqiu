package com.apk.claw.android.apps.game.super_billiards.aim.benchmark

import com.apk.claw.android.apps.game.super_billiards.aim.AngleMath
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CircularAngleStatisticsTest {
    @Test
    fun boundaryClusterUsesCircularStatistics() {
        val anglesDeg = listOf(179.0, -179.0, 178.0, -178.0)

        val medianDeg = CircularAngleStatistics.medianDeg(anglesDeg)

        val standardDeviationDeg = CircularAngleStatistics.standardDeviationDeg(anglesDeg)
        val p95DeviationDeg = CircularAngleStatistics.percentile95AbsoluteDeviationDeg(anglesDeg)

        assertTrue(abs(AngleMath.differenceDeg(targetDeg = medianDeg, currentDeg = 179.0)) <= 2.0)
        assertTrue(standardDeviationDeg < 2.0)
        assertEquals(3.0, p95DeviationDeg, 1e-9)
    }

    @Test
    fun consecutiveJumpAcrossBoundaryIsTwoDegrees() {
        assertEquals(
            2.0,
            CircularAngleStatistics.maxConsecutiveJumpDeg(listOf(179.0, -179.0)),
            1e-9,
        )
    }

    @Test
    fun nearestRankPercentileUsesCeilIndex() {
        assertEquals(
            5.0,
            CircularAngleStatistics.nearestRankPercentile(
                values = listOf(1.0, 5.0, 2.0, 3.0, 4.0),
                percentile = 0.95,
            ),
            1e-9,
        )
    }
}
