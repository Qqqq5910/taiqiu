package com.apk.claw.android.floating.floatingx

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.apk.claw.android.floating.model.FloatingOverlayPanelContent
import com.apk.claw.android.floating.model.FloatingOverlayResult
import com.apk.claw.android.floating.model.FloatingOverlayStatus
import com.apk.claw.android.floating.model.FloatingOverlayUiState
import com.apk.claw.android.floating.publish.DouYinPublishTaskOverlayStage
import com.apk.claw.android.floating.publish.PublishReminderHintPolicy
import com.apk.claw.android.floating.publish.PublishTaskOverlayPayload
import com.apk.claw.android.floating.publish.PublishTaskOverlayPresenter
import com.apk.claw.android.floating.publish.PublishTaskUiPayloadStore
import com.apk.claw.android.floating.ui.FloatingOverlayContent
import com.apk.claw.android.service.ClawAccessibilityService
import com.apk.claw.android.utils.KVUtils
import com.apk.claw.android.utils.XLog
import com.petterp.floatingx.FloatingX
import com.petterp.floatingx.assist.FxDisplayMode
import com.petterp.floatingx.assist.FxGravity
import com.petterp.floatingx.assist.FxScopeType
import com.petterp.floatingx.compose.enableComposeSupport
import com.petterp.floatingx.listener.IFxTouchListener
import com.petterp.floatingx.listener.control.IFxAppControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

object FloatingXOverlayManager {

    private const val TAG = "FloatingXOverlay"
    private const val FLOAT_TAG = "floating_overlay_tool"
    private const val KEY_FLOAT_X = "floating_overlay_tool_x"
    private const val KEY_FLOAT_Y = "floating_overlay_tool_y"
    private const val DEFAULT_BUBBLE_SIZE_DP = 70
    private const val DEFAULT_EDGE_MARGIN_DP = 16
    private const val HORIZONTAL_EDGE_INSET_DP = 8
    private const val DEFAULT_PANEL_HEIGHT_DP = 260
    private const val DEFAULT_PANEL_WIDTH_PX = 387
    private val DOUBLE_TAP_TIMEOUT_MS = ViewConfiguration.getDoubleTapTimeout().toLong()

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var isExpanded by mutableStateOf(false)
    private var currentUiState by mutableStateOf(emptyState())
    private var panelWidthPx by mutableIntStateOf(DEFAULT_PANEL_WIDTH_PX)
    private var panelMaxHeightPx by mutableIntStateOf(Int.MAX_VALUE)
    private var applicationRef: Application? = null
    private var composeView: ComposeView? = null
    private var controller: IFxAppControl? = null
    private var installPosition: FloatingXOverlayInstallPosition? = null
    private var pendingSingleTapJob: Job? = null
    private val tapPolicy = FloatingXOverlayTapPolicy(DOUBLE_TAP_TIMEOUT_MS)
    private val shownPublishReminderTaskKeys = mutableSetOf<String>()
    private val activePublishReminderHintTaskKeys = mutableSetOf<String>()

    fun show(application: Application, state: FloatingOverlayUiState) {
        cancelPendingSingleTap()
        applicationRef = application
        currentUiState = state
        isExpanded = state.initiallyExpanded && state.panelVisible

        val screenWidth = application.resources.displayMetrics.widthPixels
        val screenHeight = application.resources.displayMetrics.heightPixels
        val density = application.resources.displayMetrics.density
        val bubbleSizePx = dpToPx(application, DEFAULT_BUBBLE_SIZE_DP)
        val edgeMarginPx = dpToPx(application, DEFAULT_EDGE_MARGIN_DP)
        val horizontalInsetPx = dpToPx(application, HORIZONTAL_EDGE_INSET_DP)
        val bubbleDragRegionPx = bubbleSizePx + dpToPx(application, 12)
        val tapSlopPx = ViewConfiguration.get(application).scaledTouchSlop
        val savedX = getSavedX()
        val savedY = getSavedY()
        val desiredInstallPosition = FloatingXOverlayInstallPositionPolicy.resolve(
            density = density,
            screenWidthPx = screenWidth,
            screenHeightPx = screenHeight,
            bubbleSizePx = bubbleSizePx,
            edgeMarginPx = edgeMarginPx,
            horizontalInsetPx = horizontalInsetPx,
            panelVisible = state.panelVisible,
            bottomClearanceDp = state.bottomClearanceDp,
            savedX = savedX,
            savedY = savedY,
        )

        val existingController = controller
        if (existingController != null) {
            if (FloatingXOverlayInstallPositionPolicy.requiresReinstall(installPosition, desiredInstallPosition)) {
                existingController.cancel()
                controller = null
                composeView = null
                installPosition = null
            } else {
                syncExpandedWindowLayout()
                if (!existingController.isShow()) {
                    existingController.show()
                }
                scheduleAutoDismissIfNeeded(state)
                return
            }
        }

        panelWidthPx = (screenWidth - horizontalInsetPx * 2).coerceAtLeast(0)
        panelMaxHeightPx = screenHeight
        val overlayComposeView = ComposeView(application).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        composeView = overlayComposeView
        setComposeContent(overlayComposeView)

        var isDragging = false
        var touchDownRawX = 0f
        var touchDownRawY = 0f
        var newController: IFxAppControl? = null
        newController = FloatingX.install {
            setContext(application)
            setTag(FLOAT_TAG)
            setLayoutView(overlayComposeView)
            setManagerParams(
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            setScopeType(FxScopeType.SYSTEM)
            setGravity(FxGravity.LEFT_OR_TOP)
            enableComposeSupport()
            setDisplayMode(FxDisplayMode.Normal)
            setEnableAnimation(false)
            setEnableEdgeAdsorption(true)
            setEdgeOffset(horizontalInsetPx.toFloat())
            setEnableScrollOutsideScreen(true)
            when (val position = desiredInstallPosition) {
                is FloatingXOverlayInstallPosition.ExplicitCoordinates -> {
                    setGravity(position.gravity)
                    setXY(position.x, position.y)
                }
                is FloatingXOverlayInstallPosition.GravityOffset -> {
                    setGravity(position.gravity)
                    setOffsetXY(position.offsetX, position.offsetY)
                }
            }
            setOnClickListener { }
            setTouchListener(object : IFxTouchListener {
                override fun onDragIng(event: MotionEvent, x: Float, y: Float) {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        touchDownRawX = event.rawX
                        touchDownRawY = event.rawY
                        isDragging = false
                        return
                    }
                    val movedBeyondTapSlop =
                        abs(event.rawX - touchDownRawX) > tapSlopPx || abs(event.rawY - touchDownRawY) > tapSlopPx
                    if (movedBeyondTapSlop) {
                        isDragging = true
                    }
                }

                override fun onInterceptTouchEvent(event: MotionEvent, control: com.petterp.floatingx.view.IFxInternalHelper?): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        touchDownRawX = event.rawX
                        touchDownRawY = event.rawY
                        isDragging = false
                    }
                    return event.x <= bubbleDragRegionPx && event.y <= bubbleSizePx
                }

                override fun onUp() {
                    if (!isDragging) {
                        handleBubbleTap()
                        return
                    }
                    val currentController = newController ?: return
                    val draggedX = currentController.getX().roundToInt()
                    val draggedY = currentController.getY().roundToInt()
                    savePosition(draggedX, draggedY)
                    installPosition = FloatingXOverlayInstallPosition.ExplicitCoordinates(
                        x = draggedX.toFloat(),
                        y = draggedY.toFloat(),
                    )
                    isDragging = false
                }
            })
        }
        controller = newController
        installPosition = desiredInstallPosition
        newController?.updateConfig {
            setEnableAnimation(false)
            setEnableEdgeAdsorption(true)
            setEdgeOffset(horizontalInsetPx.toFloat())
            setEnableEdgeRebound(false)
        }
        newController?.show()
        syncCarrierWidth(isExpanded = isExpanded, widthPx = panelWidthPx)
        syncExpandedWindowLayout()
        scheduleAutoDismissIfNeeded(state)
    }

    fun update(state: FloatingOverlayUiState) {
        val app = applicationRef ?: return
        show(app, state)
    }

    fun dismiss() {
        cancelPendingSingleTap()
        controller?.cancel()
        controller = null
        composeView = null
        installPosition = null
        applicationRef = null
        isExpanded = false
        shownPublishReminderTaskKeys.clear()
        activePublishReminderHintTaskKeys.clear()
        currentUiState = emptyState()
    }

    fun hidePanel() {
        if (controller == null) return
        cancelPendingSingleTap()
        clearActivePublishReminderHint(currentUiState)
        currentUiState = currentUiState.copy(
            bubbleVisible = true,
            panelVisible = false,
        )
        isExpanded = false
        syncExpandedWindowLayout()
    }

    fun resetToIdle() {
        resetToIdleBubble()
    }

    fun isShowing(): Boolean = controller?.isShow() == true

    private fun setComposeContent(composeView: ComposeView) {
        composeView.setContent {
            val renderState = adjustPublishReminderHintStateForRender(currentUiState)
            FloatingOverlayContent(
                state = renderState,
                isExpanded = isExpanded,
                panelWidthPx = panelWidthPx,
                panelMaxHeightPx = panelMaxHeightPx,
                onPanelClose = { closePanelOrResetTerminalFailure() },
                onPrimaryActionClick = {
                    val button = currentUiState.primaryButton ?: return@FloatingOverlayContent
                    resolveAndCollapse(
                        result = button.value,
                        source = "primary",
                        resetToIdleAfterResolve = shouldResetToIdleAfterPublishTaskPrimaryAction(),
                    )
                },
                onSecondaryActionClick = {
                    val button = currentUiState.secondaryButton ?: return@FloatingOverlayContent
                    resolveAndCollapse(button.value, "secondary")
                },
                onPublishTaskPrimaryActionClick = { button ->
                    resolveAndCollapse(
                        result = button.value,
                        source = "primary",
                        resetToIdleAfterResolve = shouldResetToIdleAfterPublishTaskPrimaryAction(),
                    )
                },
                onPublishTaskVideoPlaybackFallback = { videoUri ->
                    launchVideoExternally(videoUri)
                },
            )
        }
    }

    private fun adjustPublishReminderHintStateForRender(state: FloatingOverlayUiState): FloatingOverlayUiState {
        val content = state.panelContent as? FloatingOverlayPanelContent.PublishTask ?: return state
        if (content.stage != DouYinPublishTaskOverlayStage.PUBLISH_REMINDER) return state
        val hasTrailingHint = content.trailingEmojiHint != null ||
            (content.trailingHintImageRes != null && content.trailingHintImageCount > 0)
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = state.taskId,
            metadataJson = state.metadataJson,
            overlayId = state.overlayId,
        )
        val hintState = PublishReminderHintPolicy.resolve(
            stage = content.stage,
            hasTrailingHint = hasTrailingHint,
            hasShownForTask = taskKey in shownPublishReminderTaskKeys && taskKey !in activePublishReminderHintTaskKeys,
            primaryActionInitiallyVisible = content.primaryActionInitiallyVisible,
            primaryActionRevealDelayMs = content.primaryActionRevealDelayMs,
            trailingEmojiInitiallyVisible = content.trailingEmojiInitiallyVisible,
        )
        if (hintState.shouldMarkHintShown) {
            shownPublishReminderTaskKeys += taskKey
            activePublishReminderHintTaskKeys += taskKey
        }
        val adjustedContent = content.copy(
            primaryActionInitiallyVisible = hintState.primaryActionInitiallyVisible,
            primaryActionRevealDelayMs = hintState.primaryActionRevealDelayMs,
            trailingEmojiInitiallyVisible = hintState.trailingEmojiInitiallyVisible,
        )
        return state.copy(panelContent = adjustedContent)
    }

    private fun clearActivePublishReminderHint(state: FloatingOverlayUiState) {
        val content = state.panelContent as? FloatingOverlayPanelContent.PublishTask ?: return
        if (content.stage != DouYinPublishTaskOverlayStage.PUBLISH_REMINDER) return
        val taskKey = PublishReminderHintPolicy.resolveTaskKey(
            explicitTaskId = state.taskId,
            metadataJson = state.metadataJson,
            overlayId = state.overlayId,
        )
        activePublishReminderHintTaskKeys -= taskKey
    }

    private fun closePanelOrResetTerminalFailure() {
        val content = currentUiState.panelContent as? FloatingOverlayPanelContent.PublishTask
        if (content?.stage == DouYinPublishTaskOverlayStage.PUBLISH_FAILED) {
            resetToIdleBubble()
        } else {
            hidePanel()
        }
    }

    private fun handleBubbleTap() {
        when (tapPolicy.onBubbleClick(SystemClock.uptimeMillis())) {
            FloatingXOverlayTapAction.SingleTap -> scheduleSingleTapToggle()
            FloatingXOverlayTapAction.DoubleTap -> {
                cancelPendingSingleTap()
                collapseAndLaunchApp()
            }
        }
    }

    private fun scheduleSingleTapToggle() {
        cancelPendingSingleTap()
        pendingSingleTapJob = managerScope.launch {
            delay(DOUBLE_TAP_TIMEOUT_MS)
            pendingSingleTapJob = null
            toggleExpanded()
        }
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTapJob?.cancel()
        pendingSingleTapJob = null
    }

    private fun toggleExpanded() {
        if (!currentUiState.panelVisible) {
            if (currentUiState.panelContent == null) return
            currentUiState = currentUiState.copy(panelVisible = true)
            isExpanded = true
        } else {
            isExpanded = !isExpanded
        }
        syncExpandedWindowLayout()
    }

    private fun collapseAndLaunchApp() {
        isExpanded = false
        syncExpandedWindowLayout()

        val app = applicationRef
        if (app == null) {
            XLog.w(TAG, "Skip launching app from floating bubble: applicationRef is null")
            return
        }
        if (ClawAccessibilityService.isActiveWindowPackage(app.packageName)) {
            return
        }

        val launchIntent = app.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launchIntent == null) {
            XLog.w(TAG, "Skip launching app from floating bubble: launch intent is null")
            return
        }

        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
        )
        runCatching {
            app.startActivity(launchIntent)
        }.onSuccess {
        }.onFailure { error ->
            XLog.e(TAG, "Failed to launch app from floating bubble double tap", error)
        }
    }

    private fun launchVideoExternally(videoUri: String) {
        val app = applicationRef
        if (app == null) {
            XLog.w(TAG, "Skip launching external video playback: applicationRef is null")
            return
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(videoUri), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            app.startActivity(intent)
        }.onSuccess {
        }.onFailure { error ->
            XLog.e(TAG, "Failed to launch external video playback from publish task card", error)
        }
    }

    private fun resolveAndCollapse(
        result: String,
        source: String,
        resetToIdleAfterResolve: Boolean = false,
    ) {
        cancelPendingSingleTap()
        clearActivePublishReminderHint(currentUiState)
        val state = currentUiState
        managerScope.launch {
            FloatingOverlayBridge.resolve(
                state.overlayId,
                FloatingOverlayResult(
                    overlayId = state.overlayId,
                    result = result,
                    source = source,
                    metadataJson = state.metadataJson,
                ),
            )
        }
        if (resetToIdleAfterResolve) {
            resetToIdleBubble()
        } else {
            isExpanded = false
            syncExpandedWindowLayout()
        }
    }

    private fun shouldResetToIdleAfterPublishTaskPrimaryAction(): Boolean {
        val content = currentUiState.panelContent as? FloatingOverlayPanelContent.PublishTask ?: return false
        return content.stage == DouYinPublishTaskOverlayStage.PUBLISH_SUCCESS
    }

    private fun resetToIdleBubble() {
        PublishTaskUiPayloadStore.clearAll()
        val idleState = PublishTaskOverlayPresenter.present(
            overlayId = "persistent_assistant_bubble",
            stage = DouYinPublishTaskOverlayStage.SILENT_INTRO,
            payload = PublishTaskOverlayPayload(),
        ).copy(
            initiallyExpanded = false,
            panelVisible = false,
        )
        currentUiState = idleState
        isExpanded = false
        syncExpandedWindowLayout()
    }

    private fun shouldResetToIdleAfterAutoDismiss(state: FloatingOverlayUiState): Boolean {
        val content = state.panelContent as? FloatingOverlayPanelContent.PublishTask ?: return false
        return content.stage == DouYinPublishTaskOverlayStage.PUBLISH_FAILED
    }

    private fun scheduleAutoDismissIfNeeded(state: FloatingOverlayUiState) {
        val delayMs = state.autoDismissMs ?: return
        managerScope.launch {
            delay(delayMs.coerceAtLeast(1L))
            if (currentUiState.overlayId == state.overlayId) {
                if (shouldResetToIdleAfterAutoDismiss(currentUiState)) {
                    resetToIdleBubble()
                } else {
                    isExpanded = false
                    syncExpandedWindowLayout()
                }
            }
        }
    }

    private fun syncExpandedWindowLayout() {
        val app = applicationRef ?: return
        val fxController = controller ?: return
        val hostView = composeView ?: return
        val density = app.resources.displayMetrics.density
        val screenWidth = app.resources.displayMetrics.widthPixels
        val screenHeight = app.resources.displayMetrics.heightPixels
        val horizontalInsetPx = dpToPx(app, HORIZONTAL_EDGE_INSET_DP)
        val insets = ViewCompat.getRootWindowInsets(hostView)
        val topInset = insets
            ?.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            ?.top
            ?: 0
        val bottomInset = insets
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())
            ?.bottom
            ?: 0

        if (isExpanded) {
            val beforeMoveX = fxController.getX().roundToInt()
            val beforeMoveY = fxController.getY().roundToInt()
            val layout = FloatingXOverlayLayoutPolicy.resolveExpandedWindowLayout(
                density = density,
                screenWidthPx = screenWidth,
                screenHeightPx = screenHeight,
                currentY = fxController.getY().roundToInt(),
                topInsetPx = topInset,
                bottomInsetPx = bottomInset,
                preferredPanelWidthDp = currentUiState.preferredPanelWidthDp,
                preferredPanelHeightDp = currentUiState.preferredPanelHeightDp ?: DEFAULT_PANEL_HEIGHT_DP,
                bottomClearanceDp = currentUiState.bottomClearanceDp,
            )
            panelWidthPx = layout.panelWidthPx
            panelMaxHeightPx = layout.panelMaxHeightPx
            syncCarrierWidth(isExpanded = true, widthPx = panelWidthPx)
            fxController.updateConfig {
                setEnableEdgeAdsorption(false)
                setEnableEdgeRebound(false)
            }
            fxController.move(layout.hostX.toFloat(), layout.hostY.toFloat(), false)
            scheduleExpandedMoveCorrection(
                fxController = fxController,
                hostView = hostView,
                targetX = layout.hostX,
                targetY = layout.hostY,
            )
        } else {
            panelWidthPx = (screenWidth - horizontalInsetPx * 2).coerceAtLeast(0)
            panelMaxHeightPx = screenHeight
            syncCarrierWidth(isExpanded = false, widthPx = panelWidthPx)
            val collapsedX = FloatingXOverlayLayoutPolicy.collapsedHostX(
                density = density,
                currentX = fxController.getX().roundToInt(),
                screenWidthPx = screenWidth,
            )
            fxController.updateConfig {
                setEnableEdgeAdsorption(true)
                setEnableEdgeRebound(false)
            }
            fxController.move(collapsedX.toFloat(), fxController.getY(), false)
        }
    }

    private fun scheduleExpandedMoveCorrection(
        fxController: IFxAppControl,
        hostView: ComposeView,
        targetX: Int,
        targetY: Int,
        attempt: Int = 1,
    ) {
        if (attempt > 4) return
        hostView.post {
            if (controller !== fxController || !isExpanded) return@post
            val actualX = fxController.getX().roundToInt()
            val actualY = fxController.getY().roundToInt()
            if (actualX == targetX && actualY == targetY) return@post
            fxController.updateConfig {
                setEnableEdgeAdsorption(false)
                setEnableEdgeRebound(false)
            }
            fxController.move(targetX.toFloat(), targetY.toFloat(), false)
            scheduleExpandedMoveCorrection(
                fxController = fxController,
                hostView = hostView,
                targetX = targetX,
                targetY = targetY,
                attempt = attempt + 1,
            )
        }
    }

    private fun syncCarrierWidth(isExpanded: Boolean, widthPx: Int) {
        val contentView = composeView ?: return
        contentView.layoutParams = FrameLayout.LayoutParams(
            if (isExpanded) widthPx.coerceAtLeast(0) else ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        contentView.requestLayout()

        val managerView = controller?.getManagerView() ?: return
        val layoutParams = (managerView.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        layoutParams.width = if (isExpanded) widthPx.coerceAtLeast(0) else ViewGroup.LayoutParams.WRAP_CONTENT
        layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        managerView.layoutParams = layoutParams
        managerView.requestLayout()
    }

    private fun savePosition(x: Int, y: Int) {
        KVUtils.putInt(KEY_FLOAT_X, x)
        KVUtils.putInt(KEY_FLOAT_Y, y)
    }

    private fun getSavedX(): Int? {
        val x = KVUtils.getInt(KEY_FLOAT_X, -1)
        return if (x == -1) null else x
    }

    private fun getSavedY(): Int? {
        val y = KVUtils.getInt(KEY_FLOAT_Y, -1)
        return if (y == -1) null else y
    }

    private fun dpToPx(application: Application, dp: Int): Int {
        return (dp * application.resources.displayMetrics.density).roundToInt()
    }

    private fun emptyState() = FloatingOverlayUiState(
        overlayId = "overlay_empty",
        status = FloatingOverlayStatus.IDLE,
        bubbleVisible = false,
        panelVisible = false,
    )
}
