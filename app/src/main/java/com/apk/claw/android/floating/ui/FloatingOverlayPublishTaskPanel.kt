package com.apk.claw.android.floating.ui

import android.graphics.ImageDecoder
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.apk.claw.android.R
import com.apk.claw.android.floating.OverlayCloseButtonLayoutPolicy
import com.apk.claw.android.floating.model.FloatingOverlayButtonState
import com.apk.claw.android.floating.model.FloatingOverlayButtonStyle
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.publish.DouYinPublishTaskOverlayStage
import com.apk.claw.android.floating.publish.PublishTaskCardState
import com.apk.claw.android.floating.publish.PublishTaskCardTone
import com.apk.claw.android.floating.publish.PublishTaskMediaPreviewState
import com.apk.claw.android.floating.publish.PublishTaskMetadataRowState
import com.apk.claw.android.floating.publish.PublishTaskProcessCardState
import com.apk.claw.android.floating.publish.PublishTaskProcessCardStyle
import com.apk.claw.android.v2.core.theme.ptSp
import com.bumptech.glide.Glide
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

private enum class PublishTaskPanelContentLayout {
    MESSAGE_ONLY,
    PROCESS,
    TASK,
}

private const val PUBLISH_TASK_DESCRIPTION_VISIBLE_LINES = 4.5f

@Composable
internal fun FloatingOverlayPublishTaskPanel(
    content: FloatingOverlayPanelContent.PublishTask,
    primaryButton: FloatingOverlayButtonState?,
    secondaryButton: FloatingOverlayButtonState?,
    allowScrollFallback: Boolean,
    onCloseClick: () -> Unit,
    onPrimaryActionClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
    onPublishTaskPrimaryActionClick: (FloatingOverlayButtonState) -> Unit,
    onVideoPlaybackFallback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = content.contentLayout()
    val closeButtonSpec = OverlayCloseButtonLayoutPolicy.floatingPanel()
    val hasStandaloneFooter = primaryButton != null || secondaryButton != null || content.supportingText != null

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .publishTaskPanelUnifiedBackground(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            if (content.showHeaderMeta) {
                PublishTaskPanelHeader(content = content)
                Spacer(modifier = Modifier.height(layout.headerBottomSpacing()))
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (content.stage == DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED) Modifier.padding(bottom = 12.dp) else Modifier)
                    .let { baseModifier ->
                        if (allowScrollFallback) {
                            baseModifier
                                .weight(1f, fill = true)
                                .verticalScroll(rememberScrollState())
                        } else {
                            baseModifier
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(layout.bodySpacing(content.stage)),
            ) {
                PublishTaskMessageText(
                    message = content.message,
                    messageEmphasis = content.messageEmphasis,
                    stage = content.stage,
                )

                content.processCard?.let { processCard ->
                    PublishTaskProcessCard(processCard)
                }

                content.taskCard?.let { taskCard ->
                    PublishTaskCard(
                        card = taskCard,
                        onVideoPlaybackFallback = onVideoPlaybackFallback,
                        onFooterPrimaryActionClick = onPublishTaskPrimaryActionClick,
                    )
                }
            }

            if (hasStandaloneFooter) {
                Spacer(modifier = Modifier.height(layout.footerTopSpacing(content.stage)))
                PublishTaskPanelFooter(
                    primaryButton = primaryButton,
                    secondaryButton = secondaryButton,
                    supportingText = content.supportingText,
                    trailingEmojiHint = content.trailingEmojiHint,
                    trailingHintImageRes = content.trailingHintImageRes,
                    trailingHintImageCount = content.trailingHintImageCount,
                    primaryActionInitiallyVisible = content.primaryActionInitiallyVisible,
                    primaryActionRevealDelayMs = content.primaryActionRevealDelayMs,
                    trailingEmojiInitiallyVisible = content.trailingEmojiInitiallyVisible,
                    revealKey = content.overlayId to content.stage,
                    onPrimaryActionClick = onPrimaryActionClick,
                    onSecondaryActionClick = onSecondaryActionClick,
                )
            }
        }

        Image(
            painter = painterResource(id = R.drawable.dialog_dismiss),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 4.dp, end = 4.dp)
                .size(20.dp)
                .zIndex(closeButtonSpec.zIndex)
                .clickable(onClick = onCloseClick),
        )
    }
}

@Composable
private fun PublishTaskMessageText(
    message: String,
    messageEmphasis: String?,
    stage: DouYinPublishTaskOverlayStage,
) {
    val highlightedText = "期间请勿操作手机"
    val verificationReadyEmphasis = "并在30分钟内尽快点击启动检测，超时未检测，或检测失败，任务将会判定为不达标。"
    val text = when {
        stage in setOf(DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF, DouYinPublishTaskOverlayStage.VERIFYING) &&
            message.contains(highlightedText) -> {
            buildAnnotatedString {
                append(message)
                val startIndex = message.indexOf(highlightedText)
                addStyle(
                    style = SpanStyle(
                        color = Color(0xFFFF5A5A),
                        fontWeight = FontWeight.SemiBold,
                    ),
                    start = startIndex,
                    end = startIndex + highlightedText.length,
                )
            }
        }
        stage == DouYinPublishTaskOverlayStage.VERIFICATION_READY && message.contains(verificationReadyEmphasis) -> {
            buildAnnotatedString {
                append(message)
                val startIndex = message.indexOf(verificationReadyEmphasis)
                addStyle(
                    style = SpanStyle(fontWeight = FontWeight.SemiBold),
                    start = startIndex,
                    end = startIndex + verificationReadyEmphasis.length,
                )
            }
        }
        !messageEmphasis.isNullOrBlank() && message.contains(messageEmphasis) -> {
            buildAnnotatedString {
                append(message)
                val startIndex = message.indexOf(messageEmphasis)
                addStyle(
                    style = SpanStyle(fontWeight = FontWeight.SemiBold),
                    start = startIndex,
                    end = startIndex + messageEmphasis.length,
                )
            }
        }
        else -> AnnotatedString(message)
    }
    Text(
        text = text,
        color = Color(0xFF0C0C0C),
        fontSize = 12.ptSp(),
        lineHeight = 18.ptSp(),
        fontWeight = FontWeight.Normal,
    )
}

@Composable
private fun PublishTaskPanelHeader(content: FloatingOverlayPanelContent.PublishTask) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        if (content.showHeaderMeta) {
            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = content.badgeText,
                    color = Color(0xFF999999),
                    fontSize = 10.ptSp(),
                    lineHeight = 14.ptSp(),
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = content.title,
                    color = Color(0xFF0C0C0C),
                    fontSize = 12.ptSp(),
                    lineHeight = 18.ptSp(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PublishTaskPanelFooter(
    primaryButton: FloatingOverlayButtonState?,
    secondaryButton: FloatingOverlayButtonState?,
    supportingText: String?,
    trailingEmojiHint: String?,
    trailingHintImageRes: Int?,
    trailingHintImageCount: Int,
    primaryActionInitiallyVisible: Boolean,
    primaryActionRevealDelayMs: Long?,
    trailingEmojiInitiallyVisible: Boolean,
    revealKey: Any,
    onPrimaryActionClick: () -> Unit,
    onSecondaryActionClick: () -> Unit,
) {
    var primaryActionVisible by remember(revealKey, primaryActionInitiallyVisible, primaryActionRevealDelayMs) {
        mutableStateOf(primaryActionInitiallyVisible || primaryActionRevealDelayMs == null)
    }
    val hasTrailingHint = trailingEmojiHint != null || (trailingHintImageRes != null && trailingHintImageCount > 0)
    var trailingEmojiVisible by remember(revealKey, hasTrailingHint, trailingEmojiInitiallyVisible, primaryActionRevealDelayMs) {
        mutableStateOf(hasTrailingHint && trailingEmojiInitiallyVisible)
    }

    LaunchedEffect(revealKey, primaryActionRevealDelayMs, primaryButton, hasTrailingHint) {
        val delayMs = primaryActionRevealDelayMs ?: return@LaunchedEffect
        if (primaryButton == null) return@LaunchedEffect
        delay(delayMs.coerceAtLeast(0L))
        primaryActionVisible = true
        trailingEmojiVisible = false
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        primaryButton?.let { button ->
            if (hasTrailingHint) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (primaryActionVisible) {
                        PublishTaskActionButton(
                            button = button,
                            modifier = Modifier,
                            onClick = onPrimaryActionClick,
                        )
                    } else {
                        Spacer(modifier = Modifier.width(100.dp))
                    }
                    Box(
                        modifier = Modifier.width(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (trailingEmojiVisible) {
                            if (trailingHintImageRes != null && trailingHintImageCount > 0) {
                                PublishTaskTrailingHintImages(
                                    imageRes = trailingHintImageRes,
                                    count = trailingHintImageCount,
                                )
                            } else if (trailingEmojiHint != null) {
                                Text(
                                    text = trailingEmojiHint,
                                    fontSize = 24.ptSp(),
                                    lineHeight = 38.ptSp(),
                                    color = Color(0xFF0C0C0C),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Visible,
                                )
                            }
                        }
                    }
                }
            } else {
                PublishTaskActionButton(
                    button = button,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onPrimaryActionClick,
                )
            }
        }

        secondaryButton?.let { button ->
            if (primaryButton == null) {
                PublishTaskActionButton(
                    button = button,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onSecondaryActionClick,
                )
            }
        }

        supportingText?.let { text ->
            Text(
                text = text,
                color = Color(0xFF0C0C0C),
                fontSize = 10.ptSp(),
                lineHeight = 14.ptSp(),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PublishTaskTrailingHintImages(
    imageRes: Int,
    count: Int,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count.coerceAtLeast(0)) {
            PublishTaskAnimatedHintImage(
                imageRes = imageRes,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun PublishTaskAnimatedHintImage(
    imageRes: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val drawable = remember(context, imageRes) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeDrawable(
                ImageDecoder.createSource(context.resources, imageRes),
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
            painter = painterResource(id = imageRes),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
        return
    }

    Canvas(modifier = modifier) {
        val shouldDrawFrame = frameTick >= 0
        if (shouldDrawFrame) {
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
}

@Composable
private fun PublishTaskProcessCard(card: PublishTaskProcessCardState) {
    val hasProgress = card.progress != null
    val usesAccentProcessStyle = hasProgress ||
        card.style == PublishTaskProcessCardStyle.TIKTOK_HANDOFF ||
        card.style == PublishTaskProcessCardStyle.VERIFYING
    val borderColor = when {
        usesAccentProcessStyle -> Color(0xFF37BBFD)
        card.tone == PublishTaskCardTone.SUCCESS -> Color(0xFF52AD69)
        card.tone == PublishTaskCardTone.ERROR -> Color(0xFFF6685D)
        else -> Color(0xFF0C0C0C)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .publishTaskProcessCardBackground(card.progress)
            .border(0.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = if (usesAccentProcessStyle || card.tone == PublishTaskCardTone.ERROR) 16.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (usesAccentProcessStyle || card.tone == PublishTaskCardTone.ERROR) 4.dp else 8.dp),
    ) {
        Image(
            painter = painterResource(id = card.iconRes),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        if (usesAccentProcessStyle) {
            Text(
                text = card.title,
                style = TextStyle(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFFEC99FF), Color(0xFF5EAFFF)),
                    ),
                    fontSize = 12.ptSp(),
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        } else {
            Text(
                text = card.title,
                color = borderColor,
                fontSize = 12.ptSp(),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun Modifier.publishTaskProcessCardBackground(progress: Float?): Modifier {
    return drawBehind {
        drawRect(Color.White)
        if (progress != null) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0x6637BBFD), Color(0x66E59AFF)),
                    startX = 0f,
                    endX = size.width * progress.coerceIn(0f, 1f),
                ),
                size = androidx.compose.ui.geometry.Size(
                    width = size.width * progress.coerceIn(0f, 1f),
                    height = size.height,
                ),
            )
        }
    }
}

@Composable
private fun PublishTaskCard(
    card: PublishTaskCardState,
    onVideoPlaybackFallback: (String) -> Unit,
    onFooterPrimaryActionClick: (FloatingOverlayButtonState) -> Unit,
) {
    var playingVideoUri by remember(card.mediaPreview.playableVideoUri) { mutableStateOf<String?>(null) }
    val playableVideoUri = card.mediaPreview.playableVideoUri
    val borderColor = when (card.tone) {
        PublishTaskCardTone.SUCCESS -> Color(0xFF52AD69)
        PublishTaskCardTone.ERROR -> Color(0xFFFF5A5A)
        PublishTaskCardTone.NEUTRAL -> Color(0xFF37BBFD)
    }
    val statusTextColor = when (card.tone) {
        PublishTaskCardTone.SUCCESS -> Color(0xFF52AD69)
        PublishTaskCardTone.ERROR -> Color(0xFFFF5A5A)
        PublishTaskCardTone.NEUTRAL -> Color(0xFF0C0C0C)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(0.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Image(
                    painter = painterResource(id = card.statusIconRes),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = card.statusText,
                    color = statusTextColor,
                    fontSize = 12.ptSp(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            card.countdownText?.let { countdownText ->
                Text(
                    text = countdownText,
                    style = TextStyle(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFFEC99FF), Color(0xFF5EAFFF)),
                        ),
                    ),
                    fontSize = 10.ptSp(),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PublishTaskMediaPreview(
                mediaPreview = card.mediaPreview,
                playingVideoUri = playingVideoUri,
                onClick = {
                    playableVideoUri?.let { playingVideoUri = it }
                },
                onPlaybackError = { failedVideoUri ->
                    playingVideoUri = null
                    onVideoPlaybackFallback(failedVideoUri)
                },
            )
            Column(
                modifier = Modifier
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(
                    space = 6.dp,
                    alignment = Alignment.Top,
                ),
                horizontalAlignment = Alignment.Start,
            ) {
                val rows = listOfNotNull(
                    card.titleRow?.let { it to false },
                    card.descriptionRow?.let { it to true },
                    card.hashtagsRow?.let { it to false },
                    card.poiRow?.let { it to false },
                )
                rows.forEachIndexed { index, (row, limitValueToFourAndHalfLines) ->
                    PublishTaskMetadataSection(
                        row = row,
                        showDivider = index > 0,
                        limitValueToFourAndHalfLines = limitValueToFourAndHalfLines,
                    )
                }
            }
        }

        card.footerPrimaryAction?.let { footerPrimaryAction ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 0.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PublishTaskActionButton(
                    button = footerPrimaryAction,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onFooterPrimaryActionClick(footerPrimaryAction) },
                    height = 42.dp,
                    cornerRadius = 16.dp,
                )
                card.footerSupportingText?.let { footerSupportingText ->
                    Text(
                        text = buildSupportingText(
                            fullText = footerSupportingText,
                            emphasis = card.footerSupportingTextEmphasis,
                        ),
                        color = Color(0xFF666666),
                        fontSize = 10.ptSp(),
                        lineHeight = 14.ptSp(),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PublishTaskMediaPreview(
    mediaPreview: PublishTaskMediaPreviewState,
    playingVideoUri: String?,
    onClick: () -> Unit,
    onPlaybackError: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .width(110.dp)
            .height(196.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFE9EEF7))
            .clickable(enabled = playingVideoUri == null, onClick = onClick),
    ) {
        if (playingVideoUri != null) {
            PublishTaskInlineVideoPlayer(
                videoUri = playingVideoUri,
                onPlaybackError = onPlaybackError,
            )
        } else {
            val placeholderRes = mediaPreview.coverRes ?: R.drawable.video_cover_placeholder
            AndroidView(
                factory = { context ->
                    ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                },
                update = { imageView ->
                    val coverUrl = mediaPreview.preferredCoverUrl
                    if (coverUrl == null) {
                        Glide.with(imageView).clear(imageView)
                        imageView.setImageResource(placeholderRes)
                    } else {
                        Glide.with(imageView)
                            .load(coverUrl)
                            .placeholder(placeholderRes)
                            .error(placeholderRes)
                            .fallback(placeholderRes)
                            .centerCrop()
                            .into(imageView)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (mediaPreview.showPlayButton) {
                Image(
                    painter = painterResource(id = R.drawable.video_play),
                    contentDescription = null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp),
                )
            }
            PublishTaskMediaMetaBadge(
                durationText = mediaPreview.durationText,
                sizeText = mediaPreview.sizeText,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun PublishTaskInlineVideoPlayer(
    videoUri: String,
    onPlaybackError: (String) -> Unit,
) {
    var videoView by remember(videoUri) { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember(videoUri) { mutableStateOf(false) }
    var controlsVisible by remember(videoUri) { mutableStateOf(true) }

    LaunchedEffect(isPlaying, controlsVisible, videoUri) {
        if (isPlaying && controlsVisible) {
            delay(2_000L)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(enabled = isPlaying && !controlsVisible) {
                controlsVisible = true
            },
    ) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    setOnPreparedListener { player ->
                        player.isLooping = true
                        start()
                        isPlaying = true
                        controlsVisible = true
                    }
                    setOnErrorListener { _, _, _ ->
                        isPlaying = false
                        controlsVisible = true
                        onPlaybackError(videoUri)
                        true
                    }
                    setVideoURI(Uri.parse(videoUri))
                    tag = videoUri
                    videoView = this
                }
            },
            update = { view ->
                if (view != videoView) {
                    videoView = view
                }
                if (view.tag != videoUri) {
                    isPlaying = false
                    controlsVisible = true
                    view.setVideoURI(Uri.parse(videoUri))
                    view.tag = videoUri
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (controlsVisible || !isPlaying) {
            Image(
                painter = painterResource(id = if (isPlaying) R.drawable.video_pause else R.drawable.video_play),
                contentDescription = null,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(32.dp)
                    .clickable {
                        val player = videoView ?: return@clickable
                        if (isPlaying) {
                            player.pause()
                            isPlaying = false
                            controlsVisible = true
                        } else {
                            player.start()
                            isPlaying = true
                            controlsVisible = true
                        }
                    },
            )
        }
    }

    DisposableEffect(videoUri) {
        onDispose {
            videoView?.stopPlayback()
            videoView = null
            isPlaying = false
            controlsVisible = true
        }
    }
}

@Composable
private fun PublishTaskMediaMetaBadge(
    durationText: String,
    sizeText: String,
    modifier: Modifier = Modifier,
) {
    var badgeSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (badgeSize != IntSize.Zero) {
            Box(
                modifier = Modifier
                    .width(with(density) { badgeSize.width.toDp() })
                    .height(with(density) { badgeSize.height.toDp() })
                    .clip(RoundedCornerShape(4.dp))
                    .publishTaskBadgeBackdrop()
                    .background(Color(0x800C0C0C)),
            )
        }
        Row(
            modifier = Modifier
                .onSizeChanged { badgeSize = it }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PublishTaskMediaMetaText(durationText)
            PublishTaskMediaMetaText("|", alpha = 0.8f)
            PublishTaskMediaMetaText(sizeText)
        }
    }
}

@Composable
private fun PublishTaskMediaMetaText(
    text: String,
    alpha: Float = 1f,
) {
    Text(
        text = text,
        color = Color.White.copy(alpha = alpha),
        fontSize = 8.ptSp(),
        lineHeight = 8.ptSp(),
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.08.sp,
    )
}

private fun Modifier.publishTaskBadgeBackdrop(): Modifier {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        graphicsLayer {
            renderEffect = RenderEffect
                .createBlurEffect(2f, 2f, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }
    } else {
        this
    }
}

@Composable
private fun PublishTaskMetadataSection(
    row: PublishTaskMetadataRowState,
    showDivider: Boolean = false,
    limitValueToFourAndHalfLines: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(Color(0xFFEEEEEE)),
            )
        }
        PublishTaskMetadataBlock(
            row = row,
            addTopPadding = showDivider,
            limitValueToFourAndHalfLines = limitValueToFourAndHalfLines,
        )
    }
}

@Composable
private fun PublishTaskMetadataBlock(
    row: PublishTaskMetadataRowState,
    addTopPadding: Boolean = false,
    limitValueToFourAndHalfLines: Boolean = false,
) {
    Column(
        modifier = if (addTopPadding) Modifier.padding(top = 6.dp) else Modifier,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Image(
                painter = painterResource(id = row.iconRes),
                contentDescription = null,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = row.label,
                color = Color(0xFF999999),
                fontSize = 8.ptSp(),
                lineHeight = 8.ptSp(),
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false)),
            )
        }
        PublishTaskMetadataValueText(
            value = row.value,
            limitToFourAndHalfLines = limitValueToFourAndHalfLines,
        )
        row.supportingText?.let { supportingText ->
            Text(
                text = supportingText,
                color = Color(0xFF999999),
                fontSize = 8.ptSp(),
                lineHeight = 12.ptSp(),
            )
        }
    }
}

@Composable
private fun PublishTaskMetadataValueText(
    value: String,
    limitToFourAndHalfLines: Boolean,
) {
    val descriptionLineHeight = 14.ptSp()
    val modifier = if (limitToFourAndHalfLines) {
        val density = LocalDensity.current
        val descriptionValueMaxHeight = with(density) {
            (descriptionLineHeight.toPx() * PUBLISH_TASK_DESCRIPTION_VISIBLE_LINES).toDp()
        }
        Modifier
            .heightIn(max = descriptionValueMaxHeight)
            .verticalScroll(rememberScrollState())
    } else {
        Modifier
    }

    Text(
        text = value,
        color = Color(0xFF303437),
        fontSize = 10.ptSp(),
        lineHeight = descriptionLineHeight,
        modifier = modifier,
    )
}

@Composable
private fun PublishTaskActionButton(
    button: FloatingOverlayButtonState,
    modifier: Modifier,
    onClick: () -> Unit,
    height: Dp = 42.dp,
    cornerRadius: Dp = 16.dp,
) {
    val isPrimary = button.style == FloatingOverlayButtonStyle.PRIMARY
    val backgroundColor = if (isPrimary) Color(0xFF0C0C0C) else Color.White
    val borderColor = if (isPrimary) Color.Transparent else Color(0xFF0C0C0C)
    val contentColor = if (isPrimary) Color.White else Color(0xFF0C0C0C)

    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundColor)
            .border(0.5.dp, borderColor, RoundedCornerShape(cornerRadius))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = button.text,
            color = contentColor,
            fontSize = 12.ptSp(),
            lineHeight = 18.ptSp(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

private fun Modifier.publishTaskPanelUnifiedBackground(): Modifier {
    return drawBehind {
        drawRect(Color.White)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x21D062FF), Color(0x00D062FF)),
                center = Offset(size.width * 0.8337f, size.height * 0.2088f),
                radius = maxOf(size.width * 0.5942f, size.height * 0.4192f),
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x33379AFE), Color(0x00379AFE)),
                center = Offset(size.width * 0.2609f, size.height * 0.1183f),
                radius = maxOf(size.width * 0.456f, size.height * 0.509f),
            ),
        )
    }
}

private fun FloatingOverlayPanelContent.PublishTask.contentLayout(): PublishTaskPanelContentLayout {
    return when {
        taskCard != null -> PublishTaskPanelContentLayout.TASK
        processCard != null -> PublishTaskPanelContentLayout.PROCESS
        else -> PublishTaskPanelContentLayout.MESSAGE_ONLY
    }
}

private fun PublishTaskPanelContentLayout.headerBottomSpacing(): Dp {
    return when (this) {
        PublishTaskPanelContentLayout.MESSAGE_ONLY -> 8.dp
        PublishTaskPanelContentLayout.PROCESS -> 10.dp
        PublishTaskPanelContentLayout.TASK -> 10.dp
    }
}

private fun PublishTaskPanelContentLayout.bodySpacing(
    stage: DouYinPublishTaskOverlayStage,
): Dp {
    if (
        stage == DouYinPublishTaskOverlayStage.DOWNLOAD_FAILED ||
        stage == DouYinPublishTaskOverlayStage.TIKTOK_HANDOFF ||
        stage == DouYinPublishTaskOverlayStage.VERIFYING
    ) return 12.dp
    return when (this) {
        PublishTaskPanelContentLayout.MESSAGE_ONLY -> 8.dp
        PublishTaskPanelContentLayout.PROCESS -> 10.dp
        PublishTaskPanelContentLayout.TASK -> 12.dp
    }
}

private fun PublishTaskPanelContentLayout.footerTopSpacing(stage: DouYinPublishTaskOverlayStage): Dp {
    if (stage == DouYinPublishTaskOverlayStage.VERIFICATION_FAILED_RETRYABLE) return 24.dp
    return when (this) {
        PublishTaskPanelContentLayout.MESSAGE_ONLY -> 10.dp
        PublishTaskPanelContentLayout.PROCESS -> 12.dp
        PublishTaskPanelContentLayout.TASK -> 12.dp
    }
}

private fun buildSupportingText(
    fullText: String,
    emphasis: String?,
): AnnotatedString {
    if (emphasis.isNullOrBlank()) {
        return AnnotatedString(fullText)
    }
    val startIndex = fullText.indexOf(emphasis)
    if (startIndex < 0) {
        return AnnotatedString(fullText)
    }
    val endIndex = startIndex + emphasis.length
    return buildAnnotatedString {
        append(fullText)
        addStyle(
            style = SpanStyle(
                color = Color(0xFF0C0C0C),
                fontWeight = FontWeight.SemiBold,
            ),
            start = startIndex,
            end = endIndex,
        )
    }
}
