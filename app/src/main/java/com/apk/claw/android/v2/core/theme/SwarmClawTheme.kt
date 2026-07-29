package com.apk.claw.android.v2.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun SwarmClawTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) ClawDarkColorScheme else ClawLightColorScheme

    CompositionLocalProvider(LocalClawSpacing provides DefaultClawSpacing) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ClawTypography,
            content = content,
        )
    }
}

object ClawTheme {
    val spacing: ClawSpacing
        @Composable get() = LocalClawSpacing.current
}
