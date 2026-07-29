package com.apk.claw.android.v2.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.apk.claw.android.R
import com.apk.claw.android.v2.core.components.ClawButton
import com.apk.claw.android.v2.core.components.ClawTopBar
import com.apk.claw.android.v2.core.theme.ClawTheme

@Composable
fun V2HomeScreen(
    uiState: V2HomeUiState,
    onAction: (V2HomeAction) -> Unit,
    onBackClick: (() -> Unit)? = null,
) {
    val spacing = ClawTheme.spacing
    Scaffold(
        topBar = {
            ClawTopBar(
                title = "V2 Home",
                centered = false,
                showBack = onBackClick != null,
                actionIconRes = R.drawable.ic_settings,
                onBackClick = onBackClick,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = spacing.lg, vertical = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(text = "首页迁移占位页，后续将接入权限卡片、任务状态和设置入口。", style = MaterialTheme.typography.bodyLarge)
            Text(text = "Accessibility: ${uiState.accessibilityEnabled}")
            Text(text = "Notification: ${uiState.notificationEnabled}")
            Text(text = "Overlay: ${uiState.overlayEnabled}")
            Text(text = "Battery: ${uiState.batteryEnabled}")
            Text(text = "Storage: ${uiState.storageEnabled}")
            Text(text = "Task running: ${uiState.taskRunning}")
            ClawButton(text = "刷新状态", onClick = { onAction(V2HomeAction.Refresh) })
        }
    }
}
