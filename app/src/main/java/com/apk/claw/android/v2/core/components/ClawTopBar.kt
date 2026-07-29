package com.apk.claw.android.v2.core.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import com.apk.claw.android.R
import com.apk.claw.android.v2.core.theme.ClawTheme

@Composable
fun ClawTopBar(
    title: String,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
    showBack: Boolean = false,
    @DrawableRes actionIconRes: Int? = null,
    actionText: String? = null,
    onBackClick: (() -> Unit)? = null,
    onActionClick: (() -> Unit)? = null,
) {
    val spacing = ClawTheme.spacing
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg, vertical = spacing.md),
    ) {
        if (showBack) {
            IconButton(
                onClick = { onBackClick?.invoke() },
                modifier = Modifier.align(Alignment.CenterStart),
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_back),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .align(if (centered) Alignment.Center else Alignment.CenterStart)
                .padding(
                    start = if (showBack && !centered) spacing.xxl else spacing.sm,
                    end = spacing.xxl,
                ),
        )

        Row(modifier = Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
            when {
                actionText != null -> {
                    TextButton(onClick = { onActionClick?.invoke() }) {
                        Text(text = actionText, style = MaterialTheme.typography.labelLarge)
                    }
                }

                actionIconRes != null -> {
                    IconButton(onClick = { onActionClick?.invoke() }) {
                        Icon(
                            painter = painterResource(id = actionIconRes),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                else -> {
                    Spacer(modifier = Modifier.size(spacing.xxl))
                }
            }
        }
    }
}
