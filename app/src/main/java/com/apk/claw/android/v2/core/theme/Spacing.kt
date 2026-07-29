package com.apk.claw.android.v2.core.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

@Immutable
data class ClawSpacing(
    val xs: Dp,
    val sm: Dp,
    val md: Dp,
    val lg: Dp,
    val xl: Dp,
    val xxl: Dp,
    val xxxl: Dp,
    val fieldHeight: Dp,
    val buttonHeight: Dp,
)

val DefaultClawSpacing = ClawSpacing(
    xs = 4.ptDp(),
    sm = 8.ptDp(),
    md = 12.ptDp(),
    lg = 16.ptDp(),
    xl = 20.ptDp(),
    xxl = 24.ptDp(),
    xxxl = 32.ptDp(),
    fieldHeight = 48.ptDp(),
    buttonHeight = 48.ptDp(),
)

val LocalClawSpacing = staticCompositionLocalOf { DefaultClawSpacing }
