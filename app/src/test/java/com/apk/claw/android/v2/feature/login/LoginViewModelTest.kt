package com.apk.claw.android.v2.feature.login

import com.apk.claw.android.R
import com.apk.claw.android.v2.integration.login.LoginIntegration
import com.apk.claw.android.v2.integration.login.model.LoginResult
import com.apk.claw.android.v2.integration.login.model.LoginSession
import com.apk.claw.android.v2.integration.login.model.SendCodeResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    @Test
    fun phoneInput_filtersNonDigits_and_enablesSendCode_whenPhoneValid() {
        val viewModel = LoginViewModel(loginIntegration = FakeLoginIntegration())

        viewModel.onAction(LoginAction.PhoneChanged("138-0013 8000a"))

        assertEquals("13800138000", viewModel.uiState.value.phone)
        assertTrue(viewModel.uiState.value.isPhoneValid)
        assertTrue(viewModel.uiState.value.canRequestCode)
    }

    @Test
    fun codeInput_filtersNonDigits_and_limitsToSixDigits() {
        val viewModel = LoginViewModel(loginIntegration = FakeLoginIntegration())

        viewModel.onAction(LoginAction.CodeChanged("12a34b5678"))

        assertEquals("123456", viewModel.uiState.value.code)
        assertTrue(viewModel.uiState.value.isCodeValid)
    }

    @Test
    fun sendCode_showsLoading_disablesActions_andClearsLoadingWhenSuccess() = runTest {
        val viewModel = LoginViewModel(
            loginIntegration = FakeLoginIntegration(sendCodeDelayMs = 1_000),
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))

        viewModel.onAction(LoginAction.RequestCode)

        assertTrue(viewModel.uiState.value.isRequestingCode)
        assertFalse(viewModel.uiState.value.canRequestCode)
        assertFalse(viewModel.uiState.value.canLogin)

        advanceTimeBy(1_000)
        runCurrent()

        assertFalse(viewModel.uiState.value.isRequestingCode)
        assertEquals(59, viewModel.uiState.value.remainingSeconds)
        assertNull(viewModel.uiState.value.toastMessageResId)
    }

    @Test
    fun sendCodeFailure_clearsLoading_andEmitsErrorToast() = runTest {
        val viewModel = LoginViewModel(
            loginIntegration = FakeLoginIntegration(
                sendCodeDelayMs = 1_000,
                sendCodeResult = SendCodeResult(success = false, messageResId = R.string.login_send_code_too_frequent),
            ),
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))

        viewModel.onAction(LoginAction.RequestCode)
        assertTrue(viewModel.uiState.value.isRequestingCode)

        advanceTimeBy(1_000)
        runCurrent()

        assertFalse(viewModel.uiState.value.isRequestingCode)
        assertEquals(R.string.login_send_code_too_frequent, viewModel.uiState.value.toastMessageResId)
        assertEquals(0, viewModel.uiState.value.remainingSeconds)
    }

    @Test
    fun sendCode_startsCountdown_and_resetsWhenPhoneChanges() = runTest {
        val viewModel = LoginViewModel(
            loginIntegration = FakeLoginIntegration(),
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))

        viewModel.onAction(LoginAction.RequestCode)

        assertEquals(59, viewModel.uiState.value.remainingSeconds)
        assertFalse(viewModel.uiState.value.canRequestCode)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(58, viewModel.uiState.value.remainingSeconds)

        viewModel.onAction(LoginAction.PhoneChanged("13900139000"))

        assertEquals(0, viewModel.uiState.value.remainingSeconds)
        assertTrue(viewModel.uiState.value.canRequestCode)
    }

    @Test
    fun loginButton_isEnabledOnlyWhenPhoneValid_andCodeHasSixDigits() {
        val viewModel = LoginViewModel(loginIntegration = FakeLoginIntegration())

        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))
        viewModel.onAction(LoginAction.CodeChanged("12345"))
        assertFalse(viewModel.uiState.value.canLogin)

        viewModel.onAction(LoginAction.CodeChanged("123456"))
        assertTrue(viewModel.uiState.value.canLogin)
    }

    @Test
    fun login_showsLoading_disablesActions_andClearsLoadingWhenSuccess() = runTest {
        val viewModel = LoginViewModel(
            loginIntegration = FakeLoginIntegration(loginDelayMs = 1_000),
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))
        viewModel.onAction(LoginAction.CodeChanged("123456"))

        viewModel.onAction(LoginAction.Login)

        assertTrue(viewModel.uiState.value.isSubmitting)
        assertFalse(viewModel.uiState.value.canRequestCode)
        assertFalse(viewModel.uiState.value.canLogin)

        advanceTimeBy(1_000)
        runCurrent()

        assertFalse(viewModel.uiState.value.isSubmitting)
        assertTrue(viewModel.uiState.value.loginSucceeded)
        assertEquals(R.string.login_success, viewModel.uiState.value.toastMessageResId)
    }

    @Test
    fun failedLogin_emitsToastMessage_andDoesNotFinishLogin() = runTest {
        val viewModel = LoginViewModel(
            loginIntegration = FakeLoginIntegration(),
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))
        viewModel.onAction(LoginAction.CodeChanged("000000"))

        viewModel.onAction(LoginAction.Login)
        advanceUntilIdle()

        assertEquals(R.string.login_invalid_code, viewModel.uiState.value.toastMessageResId)
        assertFalse(viewModel.uiState.value.isSubmitting)
        assertFalse(viewModel.uiState.value.loginSucceeded)
    }

    @Test
    fun successfulLogin_marksSuccess_emitsSuccessToast_andExposesSession() = runTest {
        val integration = FakeLoginIntegration()
        val viewModel = LoginViewModel(
            loginIntegration = integration,
            coroutineScope = this,
        )
        viewModel.onAction(LoginAction.PhoneChanged("13800138000"))
        viewModel.onAction(LoginAction.CodeChanged("123456"))

        viewModel.onAction(LoginAction.Login)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.loginSucceeded)
        assertFalse(viewModel.uiState.value.isSubmitting)
        assertEquals(R.string.login_success, viewModel.uiState.value.toastMessageResId)
        assertEquals("13800138000", integration.savedSession?.phone)
    }

    private class FakeLoginIntegration(
        private val sendCodeDelayMs: Long = 0,
        private val sendCodeResult: SendCodeResult = SendCodeResult(success = true),
        private val loginDelayMs: Long = 0,
    ) : LoginIntegration {
        var savedSession: LoginSession? = null

        override suspend fun sendVerificationCode(phone: String): SendCodeResult {
            if (sendCodeDelayMs > 0) delay(sendCodeDelayMs)
            return sendCodeResult
        }

        override suspend fun login(phone: String, code: String): LoginResult {
            if (loginDelayMs > 0) delay(loginDelayMs)
            return if (code == "000000") {
                LoginResult(success = false, messageResId = R.string.login_invalid_code)
            } else {
                val session = LoginSession(
                    userId = "user_$phone",
                    phone = phone,
                    accessToken = "access_$phone",
                    refreshToken = "refresh_$phone",
                    tokenType = "bearer",
                    expiresAtMillis = Long.MAX_VALUE,
                    sessionId = 1L,
                    deviceId = "test-device",
                    mqttUsername = "user_$phone",
                    mqttPassword = "access_$phone",
                )
                savedSession = session
                LoginResult(success = true, session = session)
            }
        }

        override fun readSession(): LoginSession? = savedSession

        override suspend fun refreshSession(session: LoginSession): LoginSession? = session

        override suspend fun logout() {
            savedSession = null
        }

        override fun clearSession() {
            savedSession = null
        }
    }
}
