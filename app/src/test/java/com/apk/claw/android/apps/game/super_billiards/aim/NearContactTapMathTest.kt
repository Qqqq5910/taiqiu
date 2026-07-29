package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearContactTapMathTest {
    @Test
    fun choosesPointNearGhostInsteadOfFixedMidLineFraction() {
        val result = NearContactTapMath.chooseTapDistance(
            cueToGhostDistancePx = 750.0,
            ballRadiusPx = 21.0,
            minimumOutsideCueDistancePx = 33.0,
            maximumClickDistancePx = 749.0,
            requestedBackoffRadiusMultiplier = 2.2,
            minimumBackoffRadiusMultiplier = 1.5,
            maximumBackoffRadiusMultiplier = 4.0,
        )

        assertNotNull(result)
        assertEquals(703.8, result!!.distanceFromCuePx, 0.01)
        assertEquals(46.2, result.backoffFromGhostPx, 0.01)
    }

    @Test
    fun keepsMinimumSafeGapBeforeGhostBall() {
        val result = NearContactTapMath.chooseTapDistance(
            cueToGhostDistancePx = 100.0,
            ballRadiusPx = 20.0,
            minimumOutsideCueDistancePx = 24.0,
            maximumClickDistancePx = 100.0,
            requestedBackoffRadiusMultiplier = 0.2,
            minimumBackoffRadiusMultiplier = 1.5,
            maximumBackoffRadiusMultiplier = 4.0,
        )

        assertNotNull(result)
        assertEquals(30.0, result!!.backoffFromGhostPx, 0.01)
    }

    @Test
    fun rejectsGeometryWithoutSafePointOutsideCueBall() {
        val result = NearContactTapMath.chooseTapDistance(
            cueToGhostDistancePx = 45.0,
            ballRadiusPx = 20.0,
            minimumOutsideCueDistancePx = 24.0,
            maximumClickDistancePx = 45.0,
            requestedBackoffRadiusMultiplier = 2.2,
            minimumBackoffRadiusMultiplier = 1.5,
            maximumBackoffRadiusMultiplier = 4.0,
        )

        assertNull(result)
    }

    @Test
    fun adaptsBackoffTowardOrAwayFromGhostBasedOnObservedResponse() {
        assertEquals(
            1.8,
            NearContactTapMath.adaptBackoffRadiusMultiplier(
                current = 2.2,
                response = NearContactTapMath.Response.NO_RESPONSE,
                step = 0.4,
                minimum = 1.5,
                maximum = 4.0,
            ),
            0.001,
        )
        assertEquals(
            2.6,
            NearContactTapMath.adaptBackoffRadiusMultiplier(
                current = 2.2,
                response = NearContactTapMath.Response.OVERSHOT,
                step = 0.4,
                minimum = 1.5,
                maximum = 4.0,
            ),
            0.001,
        )
    }

    @Test
    fun angularCorrectionMovesTapAroundCueByExpectedTangentDistance() {
        val command = NearContactTapMath.diagnoseAngularTapCommand(
            cuePoint = NearContactTapMath.Point(1617.0, 789.0),
            tapPointBefore = NearContactTapMath.Point(790.0, 785.0),
            tapPointAfter = NearContactTapMath.Point(791.0, 759.0),
            expectedCueDeltaRadians = Math.toRadians(1.82),
            meaningfulAngleThresholdRadians = Math.toRadians(0.35),
            minimumTapAngleDeltaRadians = Math.toRadians(0.25),
            minimumTangentialMovePx = 5.0,
        )

        assertNotNull(command)
        assertTrue(command!!.commandValid)
        assertEquals(1.803, Math.toDegrees(command.tapAngleDeltaRadians), 0.02)
        assertEquals(26.02, command.tapTangentialDeltaPx, 0.15)
        assertEquals(-0.47, command.tapRadialDeltaPx, 0.15)
    }

    @Test
    fun changingBackoffKeepsTheCommandedAngularOffset() {
        val cuePoint = NearContactTapMath.Point(1000.0, 600.0)
        val beforeAngleRadians = Math.toRadians(-178.0)
        val afterAngleRadians = beforeAngleRadians + Math.toRadians(1.82)
        val command = NearContactTapMath.diagnoseAngularTapCommand(
            cuePoint = cuePoint,
            tapPointBefore = NearContactTapMath.Point(
                cuePoint.x + kotlin.math.cos(beforeAngleRadians) * 826.5,
                cuePoint.y + kotlin.math.sin(beforeAngleRadians) * 826.5,
            ),
            tapPointAfter = NearContactTapMath.Point(
                cuePoint.x + kotlin.math.cos(afterAngleRadians) * 818.0,
                cuePoint.y + kotlin.math.sin(afterAngleRadians) * 818.0,
            ),
            expectedCueDeltaRadians = Math.toRadians(1.82),
            meaningfulAngleThresholdRadians = Math.toRadians(0.35),
            minimumTapAngleDeltaRadians = Math.toRadians(0.25),
            minimumTangentialMovePx = 5.0,
        )

        assertNotNull(command)
        assertTrue(command!!.commandValid)
        assertEquals(1.82, Math.toDegrees(command.tapAngleDeltaRadians), 0.001)
        assertEquals(-8.5, command.tapRadialDeltaPx, 0.001)
        assertTrue(kotlin.math.abs(command.tapTangentialDeltaPx) > 25.0)
    }

    @Test
    fun radiusOnlyChangeIsInvalidForMeaningfulAngularCommand() {
        val command = NearContactTapMath.diagnoseAngularTapCommand(
            cuePoint = NearContactTapMath.Point(1000.0, 600.0),
            tapPointBefore = NearContactTapMath.Point(1740.0, 600.0),
            tapPointAfter = NearContactTapMath.Point(1739.5, 600.0),
            expectedCueDeltaRadians = Math.toRadians(1.82),
            meaningfulAngleThresholdRadians = Math.toRadians(0.35),
            minimumTapAngleDeltaRadians = Math.toRadians(0.25),
            minimumTangentialMovePx = 5.0,
        )

        assertNotNull(command)
        assertFalse(command!!.commandValid)
        assertEquals(0.0, Math.toDegrees(command.tapAngleDeltaRadians), 0.001)
        assertEquals(0.0, command.tapTangentialDeltaPx, 0.001)
        assertEquals(-0.5, command.tapRadialDeltaPx, 0.001)
    }

    @Test
    fun classifiesNoResponseReversedAndOvershotCueFeedback() {
        val noResponse = NearContactTapMath.assessCueResponse(
            expectedCueDeltaRadians = Math.toRadians(1.82),
            observedCueDeltaRadians = 0.0,
            cueAngleNoiseMarginRadians = Math.toRadians(0.35),
        )
        val reversed = NearContactTapMath.assessCueResponse(
            expectedCueDeltaRadians = Math.toRadians(1.82),
            observedCueDeltaRadians = Math.toRadians(-0.8),
            cueAngleNoiseMarginRadians = Math.toRadians(0.35),
        )
        val overshot = NearContactTapMath.assessCueResponse(
            expectedCueDeltaRadians = Math.toRadians(1.82),
            observedCueDeltaRadians = Math.toRadians(2.5),
            cueAngleNoiseMarginRadians = Math.toRadians(0.35),
        )

        assertEquals(NearContactTapMath.Response.NO_RESPONSE, noResponse!!.response)
        assertEquals(NearContactTapMath.Response.REVERSED, reversed!!.response)
        assertEquals(NearContactTapMath.Response.OVERSHOT, overshot!!.response)
        assertEquals(2.5 / 1.82, overshot.cueResponseRatio!!, 0.001)
    }
}
