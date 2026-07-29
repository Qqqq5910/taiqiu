package com.apk.claw.android.apps.game.super_billiards.aim

import kotlin.math.acos
import kotlin.math.sqrt

object TrainingCandidateGeometryMath {
    private const val SINGLE_TARGET_CUE_RADIUS_BLEND_WEIGHT = 0.35
    private const val SINGLE_TARGET_TARGET_RADIUS_BLEND_WEIGHT = 0.50

    data class Point(val x: Double, val y: Double)

    data class Bounds(
        val left: Double,
        val top: Double,
        val right: Double,
        val bottom: Double,
    ) {
        fun contains(point: Point): Boolean =
            point.x in left..right && point.y in top..bottom
    }

    data class Obstacle(
        val id: String,
        val center: Point,
    )

    data class PathReview(
        val blocked: Boolean,
        val nearestObstacleId: String?,
        val nearestObstacleCenter: Point?,
        val pathClearancePx: Double?,
        val blockingThresholdPx: Double,
        val clearanceMarginPx: Double?,
    )

    data class CueContactReview(
        val rayClearancePx: Double,
        val collisionDiameterPx: Double,
        val contactMarginPx: Double,
        val requiredContactMarginPx: Double,
        val robustForSingleTap: Boolean,
    )

    data class CandidateReview(
        val ghostBall: Point,
        val cutAngleDeg: Double,
        val cueToGhostDistance: Double,
        val targetToPocketDistance: Double,
        val cueContact: CueContactReview,
        val cuePath: PathReview,
        val targetPath: PathReview,
        val ghostBallInsideTable: Boolean,
        val pocketApproachValid: Boolean,
    )

    data class RankingSignals(
        val localScore: Double,
        val rankScore: Double,
        val policyLabel: String?,
        val policyConfidence: Double?,
    )

    data class GateDecision(
        val predictionValidationEligible: Boolean,
        val hardRejectReason: String?,
        val softRankingFactors: List<String>,
    )

    fun appliesTo(gameMode: String): Boolean =
        gameMode.equals("8_ball_training_arena", ignoreCase = true) ||
            gameMode.equals("training_arena", ignoreCase = true)

    fun robustBallRadius(
        detectedRadii: List<Double>,
        fallbackRadius: Double,
        minRadius: Double,
        maxRadius: Double,
    ): Double {
        val radii = detectedRadii
            .filter { it.isFinite() && it > 0.0 }
            .map { it.coerceIn(minRadius, maxRadius) }
            .sorted()
        if (radii.isEmpty()) return fallbackRadius.coerceIn(minRadius, maxRadius)
        val middle = radii.size / 2
        val median = if (radii.size % 2 == 1) {
            radii[middle]
        } else {
            (radii[middle - 1] + radii[middle]) / 2.0
        }
        return median.coerceIn(minRadius, maxRadius)
    }

    fun singleTargetTrainingBallRadius(
        targetRadius: Double,
        cueRadius: Double,
        minRadius: Double,
        maxRadius: Double,
    ): Double {
        val boundedTargetRadius = targetRadius.coerceIn(minRadius, maxRadius)
        val boundedCueRadius = cueRadius.coerceIn(minRadius, maxRadius)
        if (boundedCueRadius > boundedTargetRadius * 1.6) return boundedTargetRadius
        if (boundedTargetRadius > boundedCueRadius * 1.6) return boundedCueRadius
        if (boundedCueRadius <= boundedTargetRadius) {
            return (
                boundedCueRadius +
                    (boundedTargetRadius - boundedCueRadius) * SINGLE_TARGET_TARGET_RADIUS_BLEND_WEIGHT
                ).coerceIn(minRadius, maxRadius)
        }
        return (
            boundedTargetRadius +
                (boundedCueRadius - boundedTargetRadius) * SINGLE_TARGET_CUE_RADIUS_BLEND_WEIGHT
            ).coerceIn(minRadius, maxRadius)
    }

    fun evaluate(
        cueBall: Point,
        targetBall: Point,
        safePocket: Point,
        tableBounds: Bounds,
        ballRadius: Double,
        obstacles: List<Obstacle>,
        targetObstacleId: String? = null,
    ): CandidateReview {
        val pocketDx = safePocket.x - targetBall.x
        val pocketDy = safePocket.y - targetBall.y
        val targetToPocketDistance = sqrt(pocketDx * pocketDx + pocketDy * pocketDy)
        val ghostBall = if (targetToPocketDistance > EPSILON) {
            Point(
                x = targetBall.x - pocketDx / targetToPocketDistance * ballRadius * 2.0,
                y = targetBall.y - pocketDy / targetToPocketDistance * ballRadius * 2.0,
            )
        } else {
            targetBall
        }
        val cueDx = ghostBall.x - cueBall.x
        val cueDy = ghostBall.y - cueBall.y
        val cueToGhostDistance = sqrt(cueDx * cueDx + cueDy * cueDy)
        val pocketApproachDot = cueDx * pocketDx + cueDy * pocketDy
        val pocketApproachValid = targetToPocketDistance > EPSILON &&
            cueToGhostDistance > EPSILON &&
            pocketApproachDot > 0.0
        val cutAngleDeg = angleBetweenDegrees(cueDx, cueDy, pocketDx, pocketDy)
        val cueContact = reviewCueContact(
            cueBall = cueBall,
            ghostBall = ghostBall,
            targetBall = targetBall,
            ballRadius = ballRadius,
        )
        val filteredObstacles = obstacles.filter { obstacle ->
            obstacle.id != targetObstacleId &&
                distance(obstacle.center, cueBall) >= ballRadius * ENDPOINT_DUPLICATE_EXCLUSION_RADIUS_MULTIPLIER &&
                distance(obstacle.center, targetBall) >= ballRadius * ENDPOINT_DUPLICATE_EXCLUSION_RADIUS_MULTIPLIER
        }
        val cuePath = reviewPath(cueBall, ghostBall, filteredObstacles, ballRadius)
        val targetPath = reviewPath(targetBall, safePocket, filteredObstacles, ballRadius)
        return CandidateReview(
            ghostBall = ghostBall,
            cutAngleDeg = cutAngleDeg,
            cueToGhostDistance = cueToGhostDistance,
            targetToPocketDistance = targetToPocketDistance,
            cueContact = cueContact,
            cuePath = cuePath,
            targetPath = targetPath,
            ghostBallInsideTable = tableBounds.contains(ghostBall),
            pocketApproachValid = pocketApproachValid,
        )
    }

    fun hardRejectReason(review: CandidateReview): String? = when {
        !review.ghostBallInsideTable -> "ghost_point_outside_table"
        !review.pocketApproachValid -> "pocket_approach_invalid"
        review.cuePath.blocked -> "cue_path_blocked"
        review.targetPath.blocked -> "target_path_blocked"
        else -> null
    }

    fun singleTapGhostBallRejectReason(review: CandidateReview): String? =
        hardRejectReason(review) ?: review.cueContact.takeIf { !it.robustForSingleTap }?.let { contact ->
            "cue_contact_margin_too_small marginPx=${roundMetric(contact.contactMarginPx)} requiredPx=${roundMetric(contact.requiredContactMarginPx)} cutAngleDeg=${roundMetric(review.cutAngleDeg)}"
        }

    fun gateForPredictionValidation(
        review: CandidateReview,
        rankingSignals: RankingSignals,
        minScreenPx: Double,
        legacyMaxCutAngleDeg: Double,
        legacyMaxTargetToPocketNorm: Double,
        legacyMinLocalScore: Double,
        legacyMinRankScore: Double,
    ): GateDecision {
        val hardRejectReason = hardRejectReason(review)
        val softRankingFactors = buildList {
            if (review.pocketApproachValid && review.cutAngleDeg > legacyMaxCutAngleDeg) {
                add("large_but_physically_forward_cut")
            }
            if (review.targetToPocketDistance / minScreenPx.coerceAtLeast(1.0) > legacyMaxTargetToPocketNorm) {
                add("long_target_to_pocket_distance")
            }
            if (rankingSignals.localScore < legacyMinLocalScore) add("low_local_score")
            if (rankingSignals.rankScore < legacyMinRankScore) add("low_rank_score")
            if (rankingSignals.policyLabel.equals("bad", ignoreCase = true)) add("policy_bad")
        }
        return GateDecision(
            predictionValidationEligible = hardRejectReason == null,
            hardRejectReason = hardRejectReason,
            softRankingFactors = softRankingFactors,
        )
    }

    fun selectModeSpecificHardRejectReason(
        gameMode: String,
        legacyHardRejectReason: String?,
        trainingReview: CandidateReview?,
    ): String? = if (appliesTo(gameMode) && trainingReview != null) {
        hardRejectReason(trainingReview)
    } else {
        legacyHardRejectReason
    }

    fun isPhysicallyForwardCut(cutAngleDeg: Double): Boolean =
        cutAngleDeg.isFinite() && cutAngleDeg < PHYSICAL_FORWARD_CUT_LIMIT_DEG

    fun shouldKeepCurrentDirectionFullPower(
        generatedCandidateCount: Int,
        predictionValidationEligibleCount: Int,
    ): Boolean = generatedCandidateCount > 0 && predictionValidationEligibleCount == 0

    private fun reviewPath(
        start: Point,
        end: Point,
        obstacles: List<Obstacle>,
        ballRadius: Double,
    ): PathReview {
        val blockingThresholdPx = ballRadius * 2.0
        val nearest = obstacles
            .map { obstacle ->
                val clearance = distancePointToSegment(obstacle.center, start, end)
                Triple(obstacle, clearance, clearance - blockingThresholdPx)
            }
            .minByOrNull { it.third }
        return PathReview(
            blocked = nearest?.second?.let { it < blockingThresholdPx } == true,
            nearestObstacleId = nearest?.first?.id,
            nearestObstacleCenter = nearest?.first?.center,
            pathClearancePx = nearest?.second,
            blockingThresholdPx = blockingThresholdPx,
            clearanceMarginPx = nearest?.third,
        )
    }

    private fun reviewCueContact(
        cueBall: Point,
        ghostBall: Point,
        targetBall: Point,
        ballRadius: Double,
    ): CueContactReview {
        val collisionDiameterPx = (ballRadius * 2.0).coerceAtLeast(EPSILON)
        val rayClearancePx = distancePointToRay(targetBall, cueBall, ghostBall)
        val contactMarginPx = collisionDiameterPx - rayClearancePx
        val requiredContactMarginPx = (ballRadius * SINGLE_TAP_CONTACT_MARGIN_RADIUS_FRACTION)
            .coerceAtLeast(MIN_SINGLE_TAP_CONTACT_MARGIN_PX)
        return CueContactReview(
            rayClearancePx = rayClearancePx,
            collisionDiameterPx = collisionDiameterPx,
            contactMarginPx = contactMarginPx,
            requiredContactMarginPx = requiredContactMarginPx,
            robustForSingleTap = contactMarginPx >= requiredContactMarginPx,
        )
    }

    private fun distancePointToSegment(point: Point, start: Point, end: Point): Double {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= EPSILON) return distance(point, start)
        val projection = (((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared)
            .coerceIn(0.0, 1.0)
        val projectionX = start.x + projection * dx
        val projectionY = start.y + projection * dy
        val deltaX = point.x - projectionX
        val deltaY = point.y - projectionY
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }

    private fun distancePointToRay(point: Point, origin: Point, through: Point): Double {
        val dx = through.x - origin.x
        val dy = through.y - origin.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= EPSILON) return distance(point, origin)
        val projection = (((point.x - origin.x) * dx + (point.y - origin.y) * dy) / lengthSquared)
            .coerceAtLeast(0.0)
        val projectionX = origin.x + projection * dx
        val projectionY = origin.y + projection * dy
        val deltaX = point.x - projectionX
        val deltaY = point.y - projectionY
        return sqrt(deltaX * deltaX + deltaY * deltaY)
    }

    private fun roundMetric(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    private fun angleBetweenDegrees(
        firstX: Double,
        firstY: Double,
        secondX: Double,
        secondY: Double,
    ): Double {
        val firstLength = sqrt(firstX * firstX + firstY * firstY)
        val secondLength = sqrt(secondX * secondX + secondY * secondY)
        if (firstLength <= EPSILON || secondLength <= EPSILON) return 180.0
        val cosine = ((firstX * secondX + firstY * secondY) / (firstLength * secondLength)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cosine))
    }

    private fun distance(first: Point, second: Point): Double {
        val dx = first.x - second.x
        val dy = first.y - second.y
        return sqrt(dx * dx + dy * dy)
    }

    private const val EPSILON = 1e-6
    private const val ENDPOINT_DUPLICATE_EXCLUSION_RADIUS_MULTIPLIER = 0.75
    private const val PHYSICAL_FORWARD_CUT_LIMIT_DEG = 90.0
    private const val SINGLE_TAP_CONTACT_MARGIN_RADIUS_FRACTION = 0.22
    private const val MIN_SINGLE_TAP_CONTACT_MARGIN_PX = 3.0
}
