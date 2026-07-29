package com.apk.claw.android.v2.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apk.claw.android.v2.integration.home.HomeIntegration

@Composable
fun V2HomeRoute(
    homeIntegration: HomeIntegration,
    onBackClick: (() -> Unit)? = null,
) {
    val viewModel = remember(homeIntegration) {
        V2HomeViewModel(homeIntegration = homeIntegration)
    }
    val uiState = viewModel.uiState.collectAsStateWithLifecycle()

    V2HomeScreen(
        uiState = uiState.value,
        onAction = viewModel::onAction,
        onBackClick = onBackClick,
    )
}
