package com.apk.claw.android.v2.feature.template

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController

@Composable
fun V2TemplateRoute(
    navController: NavController? = null,
    initialDestination: V2TemplateDestination = V2TemplateDestination(),
) {
    val viewModel = remember(initialDestination.source) {
        V2TemplateViewModel(initialDestination = initialDestination)
    }
    val uiState = viewModel.uiState.collectAsStateWithLifecycle()

    V2TemplateScreen(
        uiState = uiState.value,
        onAction = viewModel::onAction,
        onBackClick = navController?.let { { it.popBackStack() } },
    )
}
