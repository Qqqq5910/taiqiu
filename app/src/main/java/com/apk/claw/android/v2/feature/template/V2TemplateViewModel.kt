package com.apk.claw.android.v2.feature.template

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class V2TemplateViewModel(
    initialDestination: V2TemplateDestination = V2TemplateDestination(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        V2TemplateUiState(source = initialDestination.source),
    )
    val uiState: StateFlow<V2TemplateUiState> = _uiState.asStateFlow()

    fun onAction(action: V2TemplateAction) {
        when (action) {
            is V2TemplateAction.InputChanged -> {
                _uiState.update { it.copy(note = action.value) }
            }

            V2TemplateAction.PrimaryButtonClicked -> {
                _uiState.update { state ->
                    state.copy(clickCount = state.clickCount + 1)
                }
            }
        }
    }

    companion object {
        fun fromSavedStateHandle(savedStateHandle: SavedStateHandle): V2TemplateViewModel {
            return V2TemplateViewModel(
                initialDestination = savedStateHandle.toRoute<V2TemplateDestination>(),
            )
        }
    }
}
