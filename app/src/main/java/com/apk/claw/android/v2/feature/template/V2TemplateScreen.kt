package com.apk.claw.android.v2.feature.template

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.apk.claw.android.R
import com.apk.claw.android.v2.core.components.ClawButton
import com.apk.claw.android.v2.core.components.ClawTextField
import com.apk.claw.android.v2.core.components.ClawTopBar
import com.apk.claw.android.v2.core.theme.ClawTheme
import com.apk.claw.android.v2.core.theme.SwarmClawTheme

@Composable
fun V2TemplateScreen(
    uiState: V2TemplateUiState,
    onAction: (V2TemplateAction) -> Unit,
    onBackClick: (() -> Unit)? = null,
) {
    val spacing = ClawTheme.spacing
    Scaffold(
        topBar = {
            ClawTopBar(
                title = "V2 Template",
                centered = false,
                showBack = onBackClick != null,
                onBackClick = onBackClick,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.lg, vertical = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            Text(
                text = "Source: ${uiState.source}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "新页面默认采用 Route / Screen / ViewModel / UiState / Action 结构，并通过 @Serializable route 实现类型安全导航。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            ClawTextField(
                value = uiState.note,
                onValueChange = { onAction(V2TemplateAction.InputChanged(it)) },
                label = "说明",
                placeholder = "输入一些文本验证状态流更新",
            )
            ClawButton(
                text = "点击次数 ${uiState.clickCount}",
                onClick = { onAction(V2TemplateAction.PrimaryButtonClicked) },
            )
            Text(
                text = stringResource(id = R.string.app_slogan),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun V2TemplateScreenPreview() {
    SwarmClawTheme {
        V2TemplateScreen(
            uiState = V2TemplateUiState(source = "preview", note = "hello", clickCount = 2),
            onAction = {},
        )
    }
}
