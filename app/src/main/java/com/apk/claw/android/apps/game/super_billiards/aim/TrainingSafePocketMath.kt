package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object TrainingSafePocketMath {
    private const val DIRECT_POCKET_ENTRY_CLEARANCE_RADIUS_MULTIPLIER = 1.10

    data class Point(
        val x: Double,
        val y: Double,
    )

    data class Bounds(
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
    ) {
        fun contains(point: Point): Boolean =
            point.x in left..right && point.y in top..bottom

        fun minDimension(): Double = min(right - left, bottom - top)
    }

    data class Result(
        val targetToPocketDistancePx: Double,
        val targetPredictionErrorDeg: Double?,
        val projectedPocketMissPx: Double?,
        val uncertaintyReservePx: Double,
        val allowedPocketMarginPx: Double?,
        val targetLineEntersSafePocketZone: Boolean,
    )

    data class CapturePlan(
        val aimPoint: Point,
        val tableEntryPoint: Point?,
        val pocketCaptureMarginPx: Double,
        val entryDeviationPx: Double?,
        val targetPathEntersCaptureZone: Boolean,
        val rejectReason: String?,
    )

    fun captureAimPoint(
        targetPocket: Point,
        horizontalSide: Int,
        verticalSide: Int,
        ballRadiusPx: Double,
        outwardAimRadiusMultiplier: Double,
    ): Point {
        val outwardDistance = ballRadiusPx * outwardAimRadiusMultiplier
        val isCornerPocket = horizontalSide != 0 && verticalSide != 0
        val componentDistance = if (isCornerPocket) outwardDistance / sqrt(2.0) else outwardDistance
        return Point(
            x = targetPocket.x + horizontalSide * componentDistance,
            y = targetPocket.y + verticalSide * componentDistance,
        )
    }

    fun directPocketCaptureEntryPoint(
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
    ): Point {
        val horizontalSide = horizontalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val verticalSide = verticalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val inwardClearance = ballRadiusPx * DIRECT_POCKET_ENTRY_CLEARANCE_RADIUS_MULTIPLIER
        return Point(
            x = targetPocket.x - horizontalSide * inwardClearance,
            y = targetPocket.y - verticalSide * inwardClearance,
        )
    }

    fun directPredictionResponseCompensationDegrees(
        targetBall: Point,
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
        absoluteMiddlePocketCompensationDegrees: Double,
    ): Double {
        if (!absoluteMiddlePocketCompensationDegrees.isFinite() || absoluteMiddlePocketCompensationDegrees <= 0.0) {
            return 0.0
        }
        val horizontalSide = horizontalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val verticalSide = verticalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        if (horizontalSide != 0 || verticalSide == 0) return 0.0
        val targetLateralOffset = targetBall.x - targetPocket.x
        if (abs(targetLateralOffset) <= 1e-6) return 0.0
        return sign(targetLateralOffset) * verticalSide.toDouble() * absoluteMiddlePocketCompensationDegrees
    }

    fun directPredictionGhostBall(
        targetBall: Point,
        targetAimPoint: Point,
        ballRadiusPx: Double,
        targetResponseCompensationDegrees: Double,
    ): Point? {
        if (!ballRadiusPx.isFinite() || ballRadiusPx <= 0.0 || !targetResponseCompensationDegrees.isFinite()) {
            return null
        }
        val targetPathX = targetAimPoint.x - targetBall.x
        val targetPathY = targetAimPoint.y - targetBall.y
        if (abs(targetPathX) <= 1e-6 && abs(targetPathY) <= 1e-6) return null
        val compensatedTargetDirection = atan2(targetPathY, targetPathX) +
            Math.toRadians(targetResponseCompensationDegrees)
        val collisionDiameter = ballRadiusPx * 2.0
        return Point(
            x = targetBall.x - cos(compensatedTargetDirection) * collisionDiameter,
            y = targetBall.y - sin(compensatedTargetDirection) * collisionDiameter,
        )
    }

    fun directVirtualPocketAimPoint(
        targetBall: Point,
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
        outwardAimRadiusMultiplier: Double,
        middlePocketOutwardAimRadiusMultiplier: Double = outwardAimRadiusMultiplier,
    ): Point {
        val horizontalSide = horizontalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val verticalSide = verticalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val effectiveOutwardAimRadiusMultiplier = if (horizontalSide == 0 && verticalSide != 0) {
            middlePocketOutwardAimRadiusMultiplier
        } else {
            outwardAimRadiusMultiplier
        }
        val fallbackAimPoint = captureAimPoint(
            targetPocket = targetPocket,
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
            ballRadiusPx = ballRadiusPx,
            outwardAimRadiusMultiplier = effectiveOutwardAimRadiusMultiplier,
        )
        if (horizontalSide == 0 && verticalSide == 0) {
            return fallbackAimPoint
        }
        val entryPoint = directPocketCaptureEntryPoint(
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
        )
        val targetToEntryX = entryPoint.x - targetBall.x
        val targetToEntryY = entryPoint.y - targetBall.y
        if (abs(targetToEntryX) <= 1e-6 && abs(targetToEntryY) <= 1e-6) return fallbackAimPoint

        val outwardDistance = ballRadiusPx * effectiveOutwardAimRadiusMultiplier
        val isCornerPocket = horizontalSide != 0 && verticalSide != 0
        val outwardComponentDistance = if (isCornerPocket) outwardDistance / sqrt(2.0) else outwardDistance
        val requiredScales = buildList {
            if (horizontalSide != 0 && abs(targetToEntryX) > 1e-6) {
                add((targetPocket.x + horizontalSide * outwardComponentDistance - targetBall.x) / targetToEntryX)
            }
            if (verticalSide != 0 && abs(targetToEntryY) > 1e-6) {
                add((targetPocket.y + verticalSide * outwardComponentDistance - targetBall.y) / targetToEntryY)
            }
        }.filter { it.isFinite() && it > 1.0 }
        val extensionScale = requiredScales.maxOrNull()
        if (extensionScale == null) {
            return fallbackAimPoint
        }
        return Point(
            x = targetBall.x + targetToEntryX * extensionScale,
            y = targetBall.y + targetToEntryY * extensionScale,
        )
    }

    fun planCapture(
        targetBall: Point,
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
        outwardAimRadiusMultiplier: Double,
        pocketOpeningRadiusMultiplier: Double,
        cushionClearanceRadiusMultiplier: Double,
        minClearanceRadiusMultiplier: Double,
        middlePocketOutwardAimRadiusMultiplier: Double = outwardAimRadiusMultiplier,
    ): CapturePlan {
        val horizontalSide = horizontalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val verticalSide = verticalPocketSide(targetPocket, tableBounds, ballRadiusPx)
        val effectiveOutwardAimRadiusMultiplier = if (horizontalSide == 0 && verticalSide != 0) {
            middlePocketOutwardAimRadiusMultiplier
        } else {
            outwardAimRadiusMultiplier
        }
        val aimPoint = captureAimPoint(
            targetPocket = targetPocket,
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
            ballRadiusPx = ballRadiusPx,
            outwardAimRadiusMultiplier = effectiveOutwardAimRadiusMultiplier,
        )
        val pocketCaptureMarginPx = (
            ballRadiusPx * (
                pocketOpeningRadiusMultiplier -
                    cushionClearanceRadiusMultiplier -
                    minClearanceRadiusMultiplier
                )
            ).coerceAtLeast(3.0)
        val primaryPlan = assessCaptureRoute(
            targetBall = targetBall,
            targetPocket = targetPocket,
            aimPoint = aimPoint,
            tableBounds = tableBounds,
            pocketCaptureMarginPx = pocketCaptureMarginPx,
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
        )
        if (primaryPlan.targetPathEntersCaptureZone) return primaryPlan

        return tangentialBoundaryCapturePlan(
            targetBall = targetBall,
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
            outwardAimRadiusMultiplier = effectiveOutwardAimRadiusMultiplier,
            pocketCaptureMarginPx = pocketCaptureMarginPx,
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
        ) ?: railFollowingCornerCapturePlan(
            targetBall = targetBall,
            targetPocket = targetPocket,
            tableBounds = tableBounds,
            ballRadiusPx = ballRadiusPx,
            outwardAimRadiusMultiplier = effectiveOutwardAimRadiusMultiplier,
            pocketCaptureMarginPx = pocketCaptureMarginPx,
            horizontalSide = horizontalSide,
            verticalSide = verticalSide,
        ) ?: primaryPlan
    }

    private fun tangentialBoundaryCapturePlan(
        targetBall: Point,
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
        outwardAimRadiusMultiplier: Double,
        pocketCaptureMarginPx: Double,
        horizontalSide: Int,
        verticalSide: Int,
    ): CapturePlan? {
        if ((horizontalSide == 0) == (verticalSide == 0)) return null

        val outwardDistance = ballRadiusPx * outwardAimRadiusMultiplier
        val plans = listOf(-1.0, 1.0).map { direction ->
            val aimPoint = if (verticalSide != 0) {
                Point(
                    x = targetPocket.x + direction * outwardDistance,
                    y = targetPocket.y + verticalSide * outwardDistance,
                )
            } else {
                Point(
                    x = targetPocket.x + horizontalSide * outwardDistance,
                    y = targetPocket.y + direction * outwardDistance,
                )
            }
            assessCaptureRoute(
                targetBall = targetBall,
                targetPocket = targetPocket,
                aimPoint = aimPoint,
                tableBounds = tableBounds,
                pocketCaptureMarginPx = pocketCaptureMarginPx,
                horizontalSide = horizontalSide,
                verticalSide = verticalSide,
            )
        }
        return plans
            .filter { it.targetPathEntersCaptureZone }
            .minByOrNull { it.entryDeviationPx ?: Double.POSITIVE_INFINITY }
    }

    fun assessCaptureRoute(
        targetBall: Point,
        targetPocket: Point,
        aimPoint: Point,
        tableBounds: Bounds,
        pocketCaptureMarginPx: Double,
        horizontalSide: Int,
        verticalSide: Int,
    ): CapturePlan {
        if (!tableBounds.contains(targetBall)) {
            return CapturePlan(
                aimPoint = aimPoint,
                tableEntryPoint = null,
                pocketCaptureMarginPx = pocketCaptureMarginPx,
                entryDeviationPx = null,
                targetPathEntersCaptureZone = false,
                rejectReason = "target_ball_outside_table_bounds",
            )
        }
        if (horizontalSide == 0 && verticalSide == 0) {
            return CapturePlan(
                aimPoint = aimPoint,
                tableEntryPoint = null,
                pocketCaptureMarginPx = pocketCaptureMarginPx,
                entryDeviationPx = null,
                targetPathEntersCaptureZone = false,
                rejectReason = "pocket_not_on_table_boundary",
            )
        }
        if (tableBounds.contains(aimPoint)) {
            return CapturePlan(
                aimPoint = aimPoint,
                tableEntryPoint = null,
                pocketCaptureMarginPx = pocketCaptureMarginPx,
                entryDeviationPx = null,
                targetPathEntersCaptureZone = false,
                rejectReason = "pocket_capture_aim_inside_table",
            )
        }
        val tableEntryPoint = firstTableBoundaryIntersection(targetBall, aimPoint, tableBounds)
        if (tableEntryPoint == null) {
            return CapturePlan(
                aimPoint = aimPoint,
                tableEntryPoint = null,
                pocketCaptureMarginPx = pocketCaptureMarginPx,
                entryDeviationPx = null,
                targetPathEntersCaptureZone = false,
                rejectReason = "target_path_does_not_reach_pocket_boundary",
            )
        }
        val entryDeviationPx = when {
            horizontalSide != 0 && verticalSide != 0 -> distance(tableEntryPoint, targetPocket)
            horizontalSide != 0 -> abs(tableEntryPoint.y - targetPocket.y)
            else -> abs(tableEntryPoint.x - targetPocket.x)
        }
        val targetPathEntersCaptureZone = entryDeviationPx <= pocketCaptureMarginPx
        return CapturePlan(
            aimPoint = aimPoint,
            tableEntryPoint = tableEntryPoint,
            pocketCaptureMarginPx = pocketCaptureMarginPx,
            entryDeviationPx = entryDeviationPx,
            targetPathEntersCaptureZone = targetPathEntersCaptureZone,
            rejectReason = if (targetPathEntersCaptureZone) {
                null
            } else {
                "target_path_hits_cushion_before_pocket entryDeviationPx=${round(entryDeviationPx)} allowedPocketMarginPx=${round(pocketCaptureMarginPx)}"
            },
        )
    }

    fun evaluate(
        targetToPocketDistancePx: Double,
        ballRadiusPx: Double,
        pocketTolerancePx: Double?,
        projectedPocketMissPx: Double?,
        targetPredictionErrorDeg: Double?,
        targetPredictionStrongEnough: Boolean,
        targetPredictionAssociatedWithTargetBall: Boolean,
        forward: Boolean,
        angleToleranceDeg: Double,
        uncertaintyDeg: Double,
        minClearanceRadiusMultiplier: Double,
    ): Result {
        val uncertaintyReservePx = max(
            ballRadiusPx * minClearanceRadiusMultiplier,
            targetToPocketDistancePx * tan(Math.toRadians(uncertaintyDeg)),
        )
        val allowedPocketMarginPx = pocketTolerancePx
            ?.minus(uncertaintyReservePx)
            ?.coerceAtLeast(0.0)
        val targetLineEntersSafePocketZone = targetPredictionStrongEnough &&
            targetPredictionAssociatedWithTargetBall &&
            forward &&
            targetPredictionErrorDeg?.let { abs(it) <= angleToleranceDeg } == true &&
            projectedPocketMissPx?.let { miss ->
                allowedPocketMarginPx?.let { allowedMiss -> miss <= allowedMiss }
            } == true

        return Result(
            targetToPocketDistancePx = targetToPocketDistancePx,
            targetPredictionErrorDeg = targetPredictionErrorDeg,
            projectedPocketMissPx = projectedPocketMissPx,
            uncertaintyReservePx = uncertaintyReservePx,
            allowedPocketMarginPx = allowedPocketMarginPx,
            targetLineEntersSafePocketZone = targetLineEntersSafePocketZone,
        )
    }

    private fun horizontalPocketSide(targetPocket: Point, tableBounds: Bounds, ballRadiusPx: Double): Int {
        val edgeThreshold = max(ballRadiusPx * 2.0, tableBounds.minDimension() * 0.08)
        val distanceToLeft = abs(targetPocket.x - tableBounds.left)
        val distanceToRight = abs(targetPocket.x - tableBounds.right)
        return when {
            distanceToLeft <= edgeThreshold && distanceToLeft <= distanceToRight -> -1
            distanceToRight <= edgeThreshold -> 1
            else -> 0
        }
    }

    private fun verticalPocketSide(targetPocket: Point, tableBounds: Bounds, ballRadiusPx: Double): Int {
        val edgeThreshold = max(ballRadiusPx * 2.0, tableBounds.minDimension() * 0.08)
        val distanceToTop = abs(targetPocket.y - tableBounds.top)
        val distanceToBottom = abs(targetPocket.y - tableBounds.bottom)
        return when {
            distanceToTop <= edgeThreshold && distanceToTop <= distanceToBottom -> -1
            distanceToBottom <= edgeThreshold -> 1
            else -> 0
        }
    }

    private fun railFollowingCornerCapturePlan(
        targetBall: Point,
        targetPocket: Point,
        tableBounds: Bounds,
        ballRadiusPx: Double,
        outwardAimRadiusMultiplier: Double,
        pocketCaptureMarginPx: Double,
        horizontalSide: Int,
        verticalSide: Int,
    ): CapturePlan? {
        if (horizontalSide == 0 || verticalSide == 0) return null

        val outwardDistance = ballRadiusPx * outwardAimRadiusMultiplier
        val railEntryMarginPx = max(pocketCaptureMarginPx, ballRadiusPx * 1.05)
        val horizontalRailDistance = if (horizontalSide > 0) {
            tableBounds.right - targetBall.x
        } else {
            targetBall.x - tableBounds.left
        }
        val verticalRailDistance = if (verticalSide > 0) {
            tableBounds.bottom - targetBall.y
        } else {
            targetBall.y - tableBounds.top
        }
        val railContactTolerancePx = ballRadiusPx * 1.20
        val plans = mutableListOf<CapturePlan>()

        if (horizontalRailDistance in 0.0..railContactTolerancePx) {
            plans += assessCaptureRoute(
                targetBall = targetBall,
                targetPocket = targetPocket,
                aimPoint = Point(targetBall.x, targetPocket.y + verticalSide * outwardDistance),
                tableBounds = tableBounds,
                pocketCaptureMarginPx = railEntryMarginPx,
                horizontalSide = horizontalSide,
                verticalSide = verticalSide,
            )
        }
        if (verticalRailDistance in 0.0..railContactTolerancePx) {
            plans += assessCaptureRoute(
                targetBall = targetBall,
                targetPocket = targetPocket,
                aimPoint = Point(targetPocket.x + horizontalSide * outwardDistance, targetBall.y),
                tableBounds = tableBounds,
                pocketCaptureMarginPx = railEntryMarginPx,
                horizontalSide = horizontalSide,
                verticalSide = verticalSide,
            )
        }
        return plans
            .filter { it.targetPathEntersCaptureZone }
            .minByOrNull { it.entryDeviationPx ?: Double.POSITIVE_INFINITY }
    }

    private fun firstTableBoundaryIntersection(start: Point, end: Point, bounds: Bounds): Point? {
        val deltaX = end.x - start.x
        val deltaY = end.y - start.y
        val intersections = mutableListOf<Pair<Double, Point>>()

        fun addIntersection(fraction: Double, point: Point) {
            if (fraction > 0.0 && fraction <= 1.0 &&
                point.x >= bounds.left - 1e-6 && point.x <= bounds.right + 1e-6 &&
                point.y >= bounds.top - 1e-6 && point.y <= bounds.bottom + 1e-6
            ) {
                intersections += fraction to point
            }
        }

        if (deltaX < 0.0) {
            val fraction = (bounds.left - start.x) / deltaX
            addIntersection(fraction, Point(bounds.left, start.y + deltaY * fraction))
        } else if (deltaX > 0.0) {
            val fraction = (bounds.right - start.x) / deltaX
            addIntersection(fraction, Point(bounds.right, start.y + deltaY * fraction))
        }
        if (deltaY < 0.0) {
            val fraction = (bounds.top - start.y) / deltaY
            addIntersection(fraction, Point(start.x + deltaX * fraction, bounds.top))
        } else if (deltaY > 0.0) {
            val fraction = (bounds.bottom - start.y) / deltaY
            addIntersection(fraction, Point(start.x + deltaX * fraction, bounds.bottom))
        }
        return intersections.minByOrNull { it.first }?.second
    }

    private fun distance(first: Point, second: Point): Double {
        val deltaX = first.x - second.x
        val deltaY = first.y - second.y
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }

    private fun round(value: Double): String = "%.2f".format(java.util.Locale.US, value)
}
