package com.apk.claw.android.v2.core.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val PtToDpScale = 160f / 72f
private const val PtToSpScale = 1f / 0.75f

fun Float.ptDp(): Dp = (this * PtToDpScale).dp
fun Int.ptDp(): Dp = toFloat().ptDp()
fun Float.ptSp(): TextUnit = (this * PtToSpScale).sp
fun Int.ptSp(): TextUnit = toFloat().ptSp()

@Composable
fun Dp.toPxValue(): Float = with(LocalDensity.current) { this@toPxValue.toPx() }
