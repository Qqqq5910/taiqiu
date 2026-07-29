package com.apk.claw.android.v2.feature.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apk.claw.android.v2.integration.login.LoginIntegration
import kotlinx.coroutines.delay

@Composable
fun LoginRoute(
    loginIntegration: LoginIntegration,
    onLoginSuccess: () -> Unit,
) {
    val viewModel = remember(loginIntegration) {
        LoginViewModel(loginIntegration = loginIntegration)
    }
    val uiState = viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.value.loginSucceeded) {
        if (uiState.value.loginSucceeded) {
            delay(LOGIN_SUCCESS_NAVIGATION_DELAY_MS)
            onLoginSuccess()
        }
    }

    LoginScreen(
        uiState = uiState.value,
        onAction = viewModel::onAction,
    )
}

private const val LOGIN_SUCCESS_NAVIGATION_DELAY_MS = 800L
