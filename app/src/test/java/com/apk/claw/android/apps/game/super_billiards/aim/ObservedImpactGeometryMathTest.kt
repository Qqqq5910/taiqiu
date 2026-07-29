package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan2

class ObservedImpactGeometryMathTest {
    @Test
    fun historicalSecondCuePositionRecoversGhostAndPocketDirectionFromObservedCueGuide() {
        val impact = ObservedImpactGeometryMath.deriveImpactGeometry(
            cueBall = point(1363.0, 724.0),
            targetBall = point(701.0, 802.0),
            observedCueGuideAngleRadians = Math.toRadians(175.47390799333576),
            ballRadius = 25.92,
        )!!

        assertEquals(743.97, impact.observedGhostBall.x, 0.05)
        assertEquals(773.00, impact.observedGhostBall.y, 0.05)
        assertEquals(145.99, Math.toDegrees(impact.targetDirectionRadians), 0.05)
    }

    @Test
    fun nearbyObservedCueGuideCanExposeLargeTargetPocketMismatch() {
        val impact = ObservedImpactGeometryMath.deriveImpactGeometry(
            cueBall = point(1363.0, 724.0),
            targetBall = point(701.0, 802.0),
            observedCueGuideAngleRadians = Math.toRadians(177.23),
            ballRadius = 25.92,
        )!!

        val plannedPocketDirection = Math.toRadians(145.96)
        assertEquals(114.89, Math.toDegrees(impact.targetDirectionRadians), 0.05)
        assertEquals(
            31.07,
            ObservedImpactGeometryMath.angularDistanceDegrees(
                impact.targetDirectionRadians,
                plannedPocketDirection,
            ),
            0.05,
        )
        assertFalse(
            ObservedImpactGeometryMath.isDirectionStable(
                impact.targetDirectionRadians,
                plannedPocketDirection,
                maxAngleDeltaDegrees = 3.5,
            )
        )
    }

    @Test
    fun latestTrainingShotGeometryMatchesObservedTargetTravelAndRejectsBottomMiddlePocket() {
        val targetBall = point(1423.0, 743.0)
        val impact = ObservedImpactGeometryMath.deriveImpactGeometry(
            cueBall = point(1735.0, 599.0),
            targetBall = targetBall,
            observedCueGuideAngleRadians = Math.toRadians(153.2466200755883),
            ballRadius = 18.70791184971098,
        )!!
        val observedPostShotTarget = point(1147.40, 809.68)
        val observedTravelDirection = atan2(
            observedPostShotTarget.y - targetBall.y,
            observedPostShotTarget.x - targetBall.x,
        )
        val bottomMiddlePocketDirection = atan2(929.0 - targetBall.y, 1185.0 - targetBall.x)

        assertTrue(
            ObservedImpactGeometryMath.angularDistanceDegrees(
                impact.targetDirectionRadians,
                observedTravelDirection,
            ) <= 6.0,
        )
        assertTrue(
            ObservedImpactGeometryMath.angularDistanceDegrees(
                impact.targetDirectionRadians,
                bottomMiddlePocketDirection,
            ) >= 25.0,
        )
    }

    @Test
    fun guideRayThatMissesTheTargetCannotProduceImpactGeometry() {
        val impact = ObservedImpactGeometryMath.deriveImpactGeometry(
            cueBall = point(100.0, 100.0),
            targetBall = point(300.0, 200.0),
            observedCueGuideAngleRadians = 0.0,
            ballRadius = 10.0,
        )

        assertNull(impact)
    }

    @Test
    fun directionStabilityUsesDirectedAngles() {
        assertTrue(
            ObservedImpactGeometryMath.isDirectionStable(
                Math.toRadians(145.96),
                Math.toRadians(146.90),
                maxAngleDeltaDegrees = 1.0,
            )
        )
        assertFalse(
            ObservedImpactGeometryMath.isDirectionStable(
                Math.toRadians(145.96),
                Math.toRadians(-34.04),
                maxAngleDeltaDegrees = 1.0,
            )
        )
    }

    private fun point(x: Double, y: Double) = ObservedImpactGeometryMath.Point(x, y)
}
