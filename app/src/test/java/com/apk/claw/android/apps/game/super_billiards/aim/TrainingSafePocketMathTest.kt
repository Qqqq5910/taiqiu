package com.apk.claw.android.apps.game.super_billiards.aim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class TrainingSafePocketMathTest {
    @Test
    fun directMiddlePocketPredictionPassesThroughBallCenterCaptureThroat() {
        val targetBall = TrainingSafePocketMath.Point(1361.0, 743.0)
        val targetPocket = TrainingSafePocketMath.Point(1193.0, 921.0)
        val ballRadiusPx = 19.8
        val tableBounds = TrainingSafePocketMath.Bounds(
            left = 508.0,
            top = 250.0,
            right = 1878.0,
            bottom = 921.0,
        )
        val captureEntryPoint = TrainingSafePocketMath.directPocketCaptureEntryPoint(
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
        )
        val virtualPocket = TrainingSafePocketMath.directVirtualPocketAimPoint(
            targetBall = targetBall,
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
            outwardAimRadiusMultiplier = 0.45,
            middlePocketOutwardAimRadiusMultiplier = 2.10,
        )
        val targetToPocketX = virtualPocket.x - targetBall.x
        val targetToPocketY = virtualPocket.y - targetBall.y
        val targetToPocketDistance = sqrt(targetToPocketX * targetToPocketX + targetToPocketY * targetToPocketY)
        val ghostBall = TrainingSafePocketMath.Point(
            x = targetBall.x - targetToPocketX / targetToPocketDistance * ballRadiusPx * 2.0,
            y = targetBall.y - targetToPocketY / targetToPocketDistance * ballRadiusPx * 2.0,
        )
        val captureEntryLineFraction = (captureEntryPoint.y - targetBall.y) / (virtualPocket.y - targetBall.y)
        val captureEntryLineX = targetBall.x + (virtualPocket.x - targetBall.x) * captureEntryLineFraction
        val cushionContactLineFraction = (targetPocket.y - ballRadiusPx - targetBall.y) / (virtualPocket.y - targetBall.y)
        val cushionContactLineX = targetBall.x + (virtualPocket.x - targetBall.x) * cushionContactLineFraction
        val legacyPerpendicularVirtualPocket = TrainingSafePocketMath.Point(
            x = targetPocket.x,
            y = targetPocket.y + ballRadiusPx * 2.10,
        )
        val legacyLineFraction = (targetPocket.y - targetBall.y) /
            (legacyPerpendicularVirtualPocket.y - targetBall.y)
        val legacyPhysicalPocketLineX = targetBall.x +
            (legacyPerpendicularVirtualPocket.x - targetBall.x) * legacyLineFraction

        assertEquals(1193.0, captureEntryPoint.x, 1e-6)
        assertEquals(899.22, captureEntryPoint.y, 1e-3)
        assertEquals(1124.862, virtualPocket.x, 1e-3)
        assertEquals(962.58, virtualPocket.y, 1e-3)
        assertEquals(1193.0, captureEntryLineX, 1e-6)
        assertEquals(1190.871, cushionContactLineX, 1e-3)
        assertTrue(cushionContactLineX < targetPocket.x)
        assertEquals(1224.813, legacyPhysicalPocketLineX, 1e-3)
        assertEquals(1390.0, ghostBall.x, 1e-3)
        assertEquals(716.034, ghostBall.y, 1e-3)
    }

    @Test
    fun directsSingleBallMiddlePocketPredictionAtPhysicalPocketCenter() {
        val targetBall = TrainingSafePocketMath.Point(1364.0, 746.0)
        val targetPocket = TrainingSafePocketMath.Point(1193.0, 921.0)
        val ballRadiusPx = 19.8
        val tableBounds = TrainingSafePocketMath.Bounds(
            left = 508.0,
            top = 250.0,
            right = 1878.0,
            bottom = 921.0,
        )
        val compensationDeg = TrainingSafePocketMath.directPredictionResponseCompensationDegrees(
            targetBall = targetBall,
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
            absoluteMiddlePocketCompensationDegrees = 7.0,
        )
        val ghostBall = TrainingSafePocketMath.directPredictionGhostBall(
            targetBall = targetBall,
            targetAimPoint = targetPocket,
            ballRadiusPx = ballRadiusPx,
            targetResponseCompensationDegrees = compensationDeg,
        )

        assertEquals(7.0, compensationDeg, 1e-6)
        assertNotNull(ghostBall)
        assertEquals(1394.921, ghostBall!!.x, 1e-3)
        assertEquals(721.261, ghostBall.y, 1e-3)
    }

    @Test
    fun precompensatesBottomMiddleGhostForObservedTargetResponse() {
        val targetBall = TrainingSafePocketMath.Point(1358.0, 737.0)
        val targetPocket = TrainingSafePocketMath.Point(1193.0, 921.0)
        val ballRadiusPx = 17.772516257225433
        val tableBounds = TrainingSafePocketMath.Bounds(
            left = 508.0,
            top = 250.0,
            right = 1878.0,
            bottom = 921.0,
        )
        val compensationDeg = TrainingSafePocketMath.directPredictionResponseCompensationDegrees(
            targetBall = targetBall,
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
            absoluteMiddlePocketCompensationDegrees = 7.0,
        )
        val effectiveGhost = TrainingSafePocketMath.directPredictionGhostBall(
            targetBall = targetBall,
            targetAimPoint = TrainingSafePocketMath.Point(1136.0, 958.0),
            ballRadiusPx = ballRadiusPx,
            targetResponseCompensationDegrees = compensationDeg,
        )

        assertEquals(7.0, compensationDeg, 1e-6)
        assertNotNull(effectiveGhost)
        assertEquals(1386.059, effectiveGhost!!.x, 1e-3)
        assertEquals(715.180, effectiveGhost.y, 1e-3)
    }

    @Test
    fun rejectsSecondShotThatOnlyPassedLegacyNearEnoughFallback() {
        val result = TrainingSafePocketMath.evaluate(
            targetToPocketDistancePx = 500.0,
            ballRadiusPx = 20.27,
            pocketTolerancePx = 10.63,
            projectedPocketMissPx = 11.72,
            targetPredictionErrorDeg = 2.0,
            targetPredictionStrongEnough = true,
            targetPredictionAssociatedWithTargetBall = true,
            forward = true,
            angleToleranceDeg = 3.5,
            uncertaintyDeg = 0.2,
            minClearanceRadiusMultiplier = 0.08,
        )

        assertEquals(8.8846, result.allowedPocketMarginPx!!, 1e-3)
        assertFalse(result.targetLineEntersSafePocketZone)
    }

    @Test
    fun acceptsPredictionInsideReservedPocketMargin() {
        val result = TrainingSafePocketMath.evaluate(
            targetToPocketDistancePx = 300.0,
            ballRadiusPx = 20.0,
            pocketTolerancePx = 12.0,
            projectedPocketMissPx = 9.0,
            targetPredictionErrorDeg = 1.0,
            targetPredictionStrongEnough = true,
            targetPredictionAssociatedWithTargetBall = true,
            forward = true,
            angleToleranceDeg = 3.5,
            uncertaintyDeg = 0.2,
            minClearanceRadiusMultiplier = 0.08,
        )

        assertEquals(10.4, result.allowedPocketMarginPx!!, 1e-6)
        assertTrue(result.targetLineEntersSafePocketZone)
    }

    @Test
    fun rejectsUnassociatedPredictionEvenWhenGeometryFits() {
        val result = TrainingSafePocketMath.evaluate(
            targetToPocketDistancePx = 300.0,
            ballRadiusPx = 20.0,
            pocketTolerancePx = 12.0,
            projectedPocketMissPx = 9.0,
            targetPredictionErrorDeg = 1.0,
            targetPredictionStrongEnough = true,
            targetPredictionAssociatedWithTargetBall = false,
            forward = true,
            angleToleranceDeg = 3.5,
            uncertaintyDeg = 0.2,
            minClearanceRadiusMultiplier = 0.08,
        )

        assertFalse(result.targetLineEntersSafePocketZone)
    }

    @Test
    fun plansSecondShotThroughCornerPocketCaptureZone() {
        val tableBounds = TrainingSafePocketMath.Bounds(
            left = 507.0,
            top = 200.0,
            right = 2200.0,
            bottom = 921.0,
        )
        val plan = TrainingSafePocketMath.planCapture(
            targetBall = TrainingSafePocketMath.Point(703.0, 802.0),
            targetPocket = TrainingSafePocketMath.Point(507.0, 921.0),
            tableBounds = tableBounds,
            ballRadiusPx = 19.49,
            outwardAimRadiusMultiplier = 0.45,
            pocketOpeningRadiusMultiplier = 1.62,
            cushionClearanceRadiusMultiplier = 1.00,
            minClearanceRadiusMultiplier = 0.20,
        )

        assertTrue(plan.aimPoint.x < 507.0)
        assertTrue(plan.aimPoint.y > 921.0)
        assertFalse(tableBounds.contains(plan.aimPoint))
        assertNotNull(plan.tableEntryPoint)
        assertTrue(plan.entryDeviationPx!! < plan.pocketCaptureMarginPx)
        assertTrue(plan.targetPathEntersCaptureZone)
        assertNull(plan.rejectReason)
    }

    @Test
    fun plansTangentialCaptureRouteForTopMiddlePocket() {
        val plan = TrainingSafePocketMath.planCapture(
            targetBall = TrainingSafePocketMath.Point(1732.0, 599.0),
            targetPocket = TrainingSafePocketMath.Point(1194.0, 249.0),
            tableBounds = TrainingSafePocketMath.Bounds(
                left = 508.0,
                top = 250.0,
                right = 1878.0,
                bottom = 921.0,
            ),
            ballRadiusPx = 20.27,
            outwardAimRadiusMultiplier = 0.45,
            pocketOpeningRadiusMultiplier = 1.62,
            cushionClearanceRadiusMultiplier = 1.00,
            minClearanceRadiusMultiplier = 0.20,
        )

        assertTrue(plan.aimPoint.x < 1194.0)
        assertTrue(plan.aimPoint.y < 250.0)
        assertNotNull(plan.tableEntryPoint)
        assertTrue(plan.entryDeviationPx!! <= plan.pocketCaptureMarginPx)
        assertTrue(plan.targetPathEntersCaptureZone)
        assertNull(plan.rejectReason)
    }

    @Test
    fun rejectsLegacyInsideTablePocketAimPoint() {
        val plan = TrainingSafePocketMath.assessCaptureRoute(
            targetBall = TrainingSafePocketMath.Point(703.0, 802.0),
            targetPocket = TrainingSafePocketMath.Point(507.0, 921.0),
            aimPoint = TrainingSafePocketMath.Point(531.0, 897.0),
            tableBounds = TrainingSafePocketMath.Bounds(
                left = 507.0,
                top = 200.0,
                right = 2200.0,
                bottom = 921.0,
            ),
            pocketCaptureMarginPx = 19.49 * (1.62 - 1.00 - 0.20),
            horizontalSide = -1,
            verticalSide = 1,
        )

        assertFalse(plan.targetPathEntersCaptureZone)
        assertEquals("pocket_capture_aim_inside_table", plan.rejectReason)
    }

    @Test
    fun rejectsRouteThatLeavesThroughCushionAwayFromPocket() {
        val plan = TrainingSafePocketMath.assessCaptureRoute(
            targetBall = TrainingSafePocketMath.Point(703.0, 802.0),
            targetPocket = TrainingSafePocketMath.Point(507.0, 921.0),
            aimPoint = TrainingSafePocketMath.Point(620.0, 950.0),
            tableBounds = TrainingSafePocketMath.Bounds(
                left = 507.0,
                top = 200.0,
                right = 2200.0,
                bottom = 921.0,
            ),
            pocketCaptureMarginPx = 8.19,
            horizontalSide = -1,
            verticalSide = 1,
        )

        assertFalse(plan.targetPathEntersCaptureZone)
        assertTrue(plan.rejectReason!!.startsWith("target_path_hits_cushion_before_pocket"))
    }

    @Test
    fun plansRailFollowingCornerRouteForTargetAgainstRightCushion() {
        val plan = TrainingSafePocketMath.planCapture(
            targetBall = TrainingSafePocketMath.Point(1859.0, 534.0),
            targetPocket = TrainingSafePocketMath.Point(1878.0, 250.0),
            tableBounds = TrainingSafePocketMath.Bounds(
                left = 508.0,
                top = 250.0,
                right = 1878.0,
                bottom = 921.0,
            ),
            ballRadiusPx = 23.38,
            outwardAimRadiusMultiplier = 0.45,
            pocketOpeningRadiusMultiplier = 1.62,
            cushionClearanceRadiusMultiplier = 1.00,
            minClearanceRadiusMultiplier = 0.20,
        )

        assertTrue(plan.aimPoint.y < 250.0)
        assertEquals(1859.0, plan.aimPoint.x, 1e-6)
        assertTrue(plan.targetPathEntersCaptureZone)
        assertNull(plan.rejectReason)
    }
}
