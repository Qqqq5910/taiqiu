package com.apk.claw.android.v2.feature.home

import androidx.lifecycle.ViewModel
import com.apk.claw.android.v2.integration.home.HomeIntegration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class V2HomeViewModel(
    private val homeIntegration: HomeIntegration,
) : ViewModel() {

    private val _uiState = MutableStateFlow(V2HomeUiState())
    val uiState: StateFlow<V2HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun onAction(action: V2HomeAction) {
        when (action) {
            V2HomeAction.Refresh -> refresh()
        }
    }

    private fun refresh() {
        val snapshot = homeIntegration.snapshot()
        _uiState.update {
            V2HomeUiState(
                accessibilityEnabled = snapshot.accessibilityEnabled,
                notificationEnabled = snapshot.notificationEnabled,
                overlayEnabled = snapshot.overlayEnabled,
                batteryEnabled = snapshot.batteryEnabled,
                storageEnabled = snapshot.storageEnabled,
                taskRunning = snapshot.taskRunning,
            )
        }
    }
}
