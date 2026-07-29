package com.apk.claw.android.apps.game.super_billiards.aim

/**
 * Result status of one guide-line angle observation.
 *
 * VALID means the observation is structurally usable. It does not mean the
 * observation has passed Phase 1 statistical acceptance thresholds.
 */
enum class GuideAngleStatus {
    VALID,

    CUE_BALL_NOT_FOUND,
    LINE_NOT_FOUND,
    LINE_TOO_SHORT,
    AMBIGUOUS_LINES,
    ORIENTATION_UNRESOLVED,
    OCCLUDED,
    ANIMATION_UNSTABLE,
}
