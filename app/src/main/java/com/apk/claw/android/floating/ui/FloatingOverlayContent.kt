package com.apk.claw.android.floating.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.apk.claw.android.R
import com.apk.claw.android.floating.floatingx.FloatingXOverlayLayoutPolicy
import com.apk.claw.android.floating.model.FloatingOverlayBubbleBadge
import com.apk.claw.android.floating.model.FloatingOverlayBubbleBadgeStyle
import com.apk.claw.android.floating.model.FloatingOverlayButtonState
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.model.FloatingOverlayUiState
import com.apk.claw.android.v2.core.theme.SwarmClawTheme
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

private val FloatingOverlayBubbleSize = 70.dp

@Composable
internal fun FloatingOverlayContent(
    state: FloatingOverlayUiState,
    isExpanded: Boolean,
    panelWidthPx: Int,
    panelMaxHeightPx: Int,
    onPanelClose: () -> Unit,
    onPrimaryActionClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
    onPublishTaskPrimaryActionClick: (FloatingOverlayButtonState) -> Unit,
    onPublishTaskVideoPlaybackFallback: (String) -> Unit,
) {
    val layoutSpec = FloatingXOverlayLayoutPolicy.resolve(isExpanded = isExpanded)
    val panelContent = state.panelContent

    SwarmClawTheme {
        Box(contentAlignment = Alignment.TopStart) {
            if (layoutSpec.panelVisible && state.panelVisible && panelContent != null) {
                FloatingOverlayMeasuredPanel(
                    state = state,
                    content = panelContent,
                    panelWidthPx = panelWidthPx,
                    panelMaxHeightPx = panelMaxHeightPx,
                    panelTopOffsetDp = layoutSpec.panelTopOffsetDp,
                    onPanelClose = onPanelClose,
                    onPrimaryActionClick = onPrimaryActionClick,
                    onSecondaryActionClick = onSecondaryActionClick,
                    onPublishTaskPrimaryActionClick = onPublishTaskPrimaryActionClick,
                    onPublishTaskVideoPlaybackFallback = onPublishTaskVideoPlaybackFallback,
                )
            }

            FloatingOverlayBubble(bubbleBadge = state.bubbleBadge)
        }
    }
}

@Composable
private fun FloatingOverlayMeasuredPanel(
    state: FloatingOverlayUiState,
    content: FloatingOverlayPanelContent,
    panelWidthPx: Int,
    panelMaxHeightPx: Int,
    panelTopOffsetDp: Int,
    onPanelClose: () -> Unit,
    onPrimaryActionClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
    onPublishTaskPrimaryActionClick: (FloatingOverlayButtonState) -> Unit,
    onPublishTaskVideoPlaybackFallback: (String) -> Unit,
) {
    val density = LocalDensity.current
    val topOffsetPx = with(density) { panelTopOffsetDp.dp.roundToPx() }
    val safePanelWidthPx = panelWidthPx.coerceAtLeast(0)
    val safePanelMaxHeightPx = panelMaxHeightPx.coerceAtLeast(0)

    SubcomposeLayout { _ ->
        val naturalPlaceable = subcompose(FloatingOverlayPanelSlot.Measure) {
            FloatingOverlayPanelContainer(
                state = state,
                content = content,
                allowScrollFallback = false,
                onPanelClose = onPanelClose,
                onPrimaryActionClick = onPrimaryActionClick,
                onSecondaryActionClick = onSecondaryActionClick,
                onPublishTaskPrimaryActionClick = onPublishTaskPrimaryActionClick,
                onPublishTaskVideoPlaybackFallback = onPublishTaskVideoPlaybackFallback,
            )
        }.first().measure(
            Constraints(
                minWidth = safePanelWidthPx,
                maxWidth = safePanelWidthPx,
                minHeight = 0,
                maxHeight = Constraints.Infinity,
            ),
        )

        val constrainedPanelHeightPx = min(naturalPlaceable.height, safePanelMaxHeightPx)
        val requiresScrollFallback = naturalPlaceable.height > safePanelMaxHeightPx

        val panelPlaceable = subcompose(FloatingOverlayPanelSlot.Content) {
            FloatingOverlayPanelContainer(
                state = state,
                content = content,
                allowScrollFallback = requiresScrollFallback,
                onPanelClose = onPanelClose,
                onPrimaryActionClick = onPrimaryActionClick,
                onSecondaryActionClick = onSecondaryActionClick,
                onPublishTaskPrimaryActionClick = onPublishTaskPrimaryActionClick,
                onPublishTaskVideoPlaybackFallback = onPublishTaskVideoPlaybackFallback,
                modifier = if (requiresScrollFallback) Modifier.fillMaxHeight() else Modifier,
            )
        }.first().measure(
            Constraints(
                minWidth = safePanelWidthPx,
                maxWidth = safePanelWidthPx,
                minHeight = 0,
                maxHeight = constrainedPanelHeightPx,
            ),
        )

        layout(safePanelWidthPx, topOffsetPx + panelPlaceable.height) {
            panelPlaceable.place(0, topOffsetPx)
        }
    }
}

@Composable
private fun FloatingOverlayPanelContainer(
    state: FloatingOverlayUiState,
    content: FloatingOverlayPanelContent,
    allowScrollFallback: Boolean,
    onPanelClose: () -> Unit,
    onPrimaryActionClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
    onPublishTaskPrimaryActionClick: (FloatingOverlayButtonState) -> Unit,
    onPublishTaskVideoPlaybackFallback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (content) {
        is FloatingOverlayPanelContent.PublishTask -> FloatingOverlayPublishTaskPanel(
            content = content,
            primaryButton = state.primaryButton,
            secondaryButton = state.secondaryButton,
            allowScrollFallback = allowScrollFallback,
            onCloseClick = onPanelClose,
            onPrimaryActionClick = onPrimaryActionClick,
            onSecondaryActionClick = onSecondaryActionClick,
            onPublishTaskPrimaryActionClick = onPublishTaskPrimaryActionClick,
            onVideoPlaybackFallback = onPublishTaskVideoPlaybackFallback,
            modifier = modifier,
        )
    }
}

@Composable
private fun FloatingOverlayBubble(bubbleBadge: FloatingOverlayBubbleBadge?) {
    Box(
        modifier = Modifier.size(FloatingOverlayBubbleSize),
        contentAlignment = Alignment.Center,
    ) {
        FloatingOverlayAnimatedBubble(modifier = Modifier.size(FloatingOverlayBubbleSize))
        if (bubbleBadge != null) {
            BubbleBadge(
                badge = bubbleBadge,
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 4.dp, end = 4.dp),
            )
        }
    }
}

@Composable
private fun FloatingOverlayAnimatedBubble(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drawable = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(context.resources, R.drawable.floating_button),
            ).mutate()
        } else {
            null
        }
    }
    var frameTick by remember(drawable) { mutableIntStateOf(0) }

    DisposableEffect(drawable) {
        val handler = Handler(Looper.getMainLooper())
        val callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) {
                frameTick++
            }

            override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
                handler.postAtTime(what, `when`)
            }

            override fun unscheduleDrawable(who: Drawable, what: Runnable) {
                handler.removeCallbacks(what)
            }
        }
        drawable?.callback = callback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            (drawable as? AnimatedImageDrawable)?.start()
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (drawable as? AnimatedImageDrawable)?.stop()
            }
            drawable?.callback = null
        }
    }

    LaunchedEffect(drawable) {
        while (true) {
            delay(66L)
            frameTick++
        }
    }

    if (drawable == null) {
        Image(
            painter = painterResource(id = R.drawable.assistant_avatar),
            contentDescription = null,
            modifier = modifier,
        )
        return
    }

    Canvas(modifier = modifier) {
        frameTick
        drawIntoCanvas { canvas ->
            val canvasWidth = size.width.roundToInt()
            val canvasHeight = size.height.roundToInt()
            val intrinsicWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: canvasWidth
            val intrinsicHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: canvasHeight
            val scale = min(
                canvasWidth.toFloat() / intrinsicWidth.toFloat(),
                canvasHeight.toFloat() / intrinsicHeight.toFloat(),
            )
            val drawWidth = (intrinsicWidth * scale).roundToInt()
            val drawHeight = (intrinsicHeight * scale).roundToInt()
            val left = (canvasWidth - drawWidth) / 2
            val top = (canvasHeight - drawHeight) / 2
            drawable.setBounds(left, top, left + drawWidth, top + drawHeight)
            drawable.draw(canvas.nativeCanvas)
        }
    }
}

@Composable
private fun BubbleBadge(
    badge: FloatingOverlayBubbleBadge,
    modifier: Modifier = Modifier,
) {
    when (badge.style) {
        FloatingOverlayBubbleBadgeStyle.PUBLISH_TASK_STATUS -> Image(
            painter = painterResource(id = badge.iconRes),
            contentDescription = null,
            modifier = modifier.size(16.dp),
        )
    }
}

private enum class FloatingOverlayPanelSlot {
    Measure,
    Content,
}
