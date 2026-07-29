package com.apk.claw.android.apps.game.super_billiards.aim

object AngleConvention {
    const val COORDINATE_FRAME = "screen"
    const val ORIGIN = "cue_ball_center"
    const val POSITIVE_X = "screen_right"
    const val POSITIVE_Y = "screen_down"
    const val ANGLE_SOURCE = "atan2(dy, dx)"
    const val POSITIVE_ROTATION = "screen_clockwise"
    const val RANGE_MIN_DEG = -180.0
    const val RANGE_MAX_DEG_EXCLUSIVE = 180.0
    const val ZERO_DEG_DIRECTION = "screen_right"
    const val NINETY_DEG_DIRECTION = "screen_down"
    const val NEGATIVE_NINETY_DEG_DIRECTION = "screen_up"
}
