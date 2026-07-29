package com.apk.claw.android.v2.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apk.claw.android.R
import com.apk.claw.android.v2.integration.login.LoginIntegration
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.SendCodeResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class LoginViewModel(
    private val loginIntegration: LoginIntegration,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {

    private val phoneRegex = Regex("^1[3-9]\\d{9}$")
    private var countdownJob: Job? = null

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    fun onAction(action: LoginAction) {
        when (action) {
            is LoginAction.PhoneChanged -> updatePhone(action.value)
            is LoginAction.CodeChanged -> updateCode(action.value)
            LoginAction.RequestCode -> requestCode()
            LoginAction.Login -> login()
            LoginAction.ToastDismissed -> dismissToast()
        }
    }

    private fun updatePhone(raw: String) {
        val filtered = raw.filter(Char::isDigit).take(11)
        if (filtered != _uiState.value.phone && _uiState.value.remainingSeconds > 0) {
            resetCountdown()
        }
        _uiState.update { state ->
            val isValid = phoneRegex.matches(filtered)
            state.copy(
                phone = filtered,
                isPhoneValid = isValid,
            ).derive()
        }
    }

    private fun updateCode(raw: String) {
        val filtered = raw.filter(Char::isDigit).take(6)
        _uiState.update { state ->
            state.copy(
                code = filtered,
                isCodeValid = filtered.length == 6,
            ).derive()
        }
    }

    private fun requestCode() {
        if (!_uiState.value.canRequestCode) return
        val phone = _uiState.value.phone
        _uiState.update {
            it.copy(
                isRequestingCode = true,
                toastMessageResId = null,
            ).derive()
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                loginIntegration.sendVerificationCode(phone)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                SendCodeResult(success = false, messageResId = R.string.login_send_code_failed)
            }
            if (result.success) {
                startCountdown()
            } else {
                _uiState.update { state ->
                    state.copy(
                        isRequestingCode = false,
                        toastMessageResId = result.messageResId ?: R.string.login_send_code_failed,
                    ).derive()
                }
            }
        }
    }

    private fun login() {
        if (!_uiState.value.canLogin) return
        val phone = _uiState.value.phone
        val code = _uiState.value.code
        _uiState.update {
            it.copy(
                isSubmitting = true,
                toastMessageResId = null,
            ).derive()
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                loginIntegration.login(
                    phone = phone,
                    code = code,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                LoginResult(success = false, messageResId = R.string.login_failed)
            }
            _uiState.update { state ->
                if (result.success) {
                    state.copy(
                        isSubmitting = false,
                        loginSucceeded = true,
                        toastMessageResId = R.string.login_success,
                    ).derive()
                } else {
                    state.copy(
                        isSubmitting = false,
                        loginSucceeded = false,
                        toastMessageResId = result.messageResId ?: R.string.login_failed,
                    ).derive()
                }
            }
        }
    }

    private fun dismissToast() {
        _uiState.update { it.copy(toastMessageResId = null) }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        _uiState.update {
            it.copy(
                isRequestingCode = false,
                remainingSeconds = 59,
            ).derive()
        }
        countdownJob = scope.launch {
            while (_uiState.value.remainingSeconds > 0) {
                delay(1_000)
                val next = _uiState.value.remainingSeconds - 1
                if (next <= 0) {
                    resetCountdown()
                } else {
                    _uiState.update {
                        it.copy(
                            remainingSeconds = next,
                        ).derive()
                    }
                }
            }
        }
    }

    private fun resetCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        _uiState.update {
            it.copy(
                remainingSeconds = 0,
            ).derive()
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        super.onCleared()
    }

    private fun LoginUiState.derive(): LoginUiState {
        val isLoading = isRequestingCode || isSubmitting
        val requestCodeEnabled = isPhoneValid && remainingSeconds == 0 && !isLoading
        val loginEnabled = isPhoneValid && isCodeValid && !isLoading
        return copy(
            canRequestCode = requestCodeEnabled,
            canLogin = loginEnabled,
        )
    }
}
