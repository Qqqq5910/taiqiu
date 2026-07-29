package com.apk.claw.android.v2.feature.login

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apk.claw.android.R
import com.apk.claw.android.v2.core.components.ClawToastPopup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LoginFieldBorderColor = Color(0xEDEEEEEE)
private val LoginPrimaryTextColor = Color(0xFF0C0C0C)
private val LoginSecondaryTextColor = Color(0xFF999999)
private val LoginDisabledTextColor = Color(0xFFBBBBBB)
private val LoginDisabledButtonColor = Color(0xFFBBBBBB)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoginScreen(
    uiState: LoginUiState,
    onAction: (LoginAction) -> Unit,
) {
    val codeActionText = if (uiState.remainingSeconds > 0) {
        stringResource(id = R.string.login_resend_code, uiState.remainingSeconds)
    } else {
        stringResource(id = R.string.login_request_code)
    }
    val toastMessage = uiState.toastMessageResId?.let { stringResource(id = it) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scrollState = rememberScrollState()
    val codeFocusRequester = remember { FocusRequester() }
    val formBringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var phoneFocused by remember { mutableStateOf(false) }
    var codeFocused by remember { mutableStateOf(false) }
    val shouldLiftForm = phoneFocused || codeFocused
    val topSpacing by animateDpAsState(
        targetValue = if (shouldLiftForm) 16.dp else 56.dp,
        label = "login_top_spacing",
    )
    val avatarSpacing by animateDpAsState(
        targetValue = if (shouldLiftForm) 16.dp else 28.dp,
        label = "login_avatar_spacing",
    )
    val subtitleSpacing by animateDpAsState(
        targetValue = if (shouldLiftForm) 24.dp else 48.dp,
        label = "login_subtitle_spacing",
    )
    val buttonSpacing by animateDpAsState(
        targetValue = if (shouldLiftForm) 16.dp else 24.dp,
        label = "login_button_spacing",
    )

    LaunchedEffect(shouldLiftForm) {
        if (shouldLiftForm) {
            delay(120)
            formBringIntoViewRequester.bringIntoView()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawLoginBackground(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    })
                }
                .verticalScroll(scrollState)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(topSpacing))
            LoginBrandAvatar()
            Spacer(modifier = Modifier.height(avatarSpacing))
            Text(
                text = stringResource(id = R.string.login_title),
                style = TextStyle(
                    color = LoginPrimaryTextColor,
                    fontSize = 36.sp,
                    lineHeight = 42.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(id = R.string.login_subtitle),
                style = TextStyle(
                    color = LoginSecondaryTextColor,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Normal,
                ),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(subtitleSpacing))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(formBringIntoViewRequester),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LoginInputField(
                    value = uiState.phone,
                    onValueChange = { onAction(LoginAction.PhoneChanged(it)) },
                    placeholder = stringResource(id = R.string.login_phone_placeholder),
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(
                        onNext = { codeFocusRequester.requestFocus() },
                    ),
                    onFocusChanged = { phoneFocused = it },
                    inputTextStyle = TextStyle(
                        color = LoginPrimaryTextColor,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                LoginInputField(
                    value = uiState.code,
                    onValueChange = { onAction(LoginAction.CodeChanged(it)) },
                    placeholder = stringResource(id = R.string.login_code_placeholder),
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboardController?.hide()
                            focusManager.clearFocus(force = true)
                        },
                    ),
                    focusRequester = codeFocusRequester,
                    onFocusChanged = { codeFocused = it },
                    inputTextStyle = TextStyle(
                        color = LoginPrimaryTextColor,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    trailing = {
                        val interactionSource = remember { MutableInteractionSource() }
                        Text(
                            text = codeActionText,
                            color = if (uiState.canRequestCode) LoginPrimaryTextColor else LoginDisabledTextColor,
                            style = TextStyle(
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .testTag("login_request_code_action")
                                .clickable(
                                    enabled = uiState.canRequestCode,
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) {
                                    onAction(LoginAction.RequestCode)
                                    scope.launch {
                                        formBringIntoViewRequester.bringIntoView()
                                    }
                                }
                                .padding(start = 8.dp),
                        )
                    },
                )

                Spacer(modifier = Modifier.height(buttonSpacing))

                LoginPrimaryButton(
                    text = stringResource(id = R.string.login_action),
                    enabled = uiState.canLogin,
                    onClick = {
                        keyboardController?.hide()
                        focusManager.clearFocus(force = true)
                        onAction(LoginAction.Login)
                    },
                )
            }
        }

        LoginLoadingOverlay(
            visible = uiState.isRequestingCode || uiState.isSubmitting,
            message = stringResource(id = R.string.login_loading),
        )

        ClawToastPopup(
            message = toastMessage,
            visible = toastMessage != null,
            onDismiss = { onAction(LoginAction.ToastDismissed) },
        )
    }
}

private fun Modifier.drawLoginBackground(): Modifier {
    return drawWithCache {
        val purpleBrush = Brush.radialGradient(
            colors = listOf(Color(0x21D062FF), Color(0x00D062FF)),
            center = Offset(size.width * 0.8337f, size.height * 0.2088f),
            radius = size.width * 0.5942f,
        )
        val blueBrush = Brush.radialGradient(
            colors = listOf(Color(0x33379AFE), Color(0x00379AFE)),
            center = Offset(size.width * 0.2609f, size.height * 0.1183f),
            radius = size.width * 0.4560f,
        )
        onDrawBehind {
            drawRect(Color.White)
            drawRect(brush = purpleBrush)
            drawRect(brush = blueBrush)
        }
    }
}

@Composable
private fun LoginLoadingOverlay(
    visible: Boolean,
    message: String,
) {
    if (!visible) return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x33FFFFFF))
            .clickable(
                enabled = true,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier
                    .testTag("login_loading_indicator")
                    .size(32.dp),
                color = LoginPrimaryTextColor,
                strokeWidth = 3.dp,
            )
            Text(
                text = message,
                style = TextStyle(
                    color = LoginPrimaryTextColor,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LoginBrandAvatar() {
    Image(
        painter = painterResource(id = R.drawable.assistant_avatar),
        contentDescription = null,
        modifier = Modifier
            .testTag("login_brand_avatar")
            .size(130.dp),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun LoginInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    keyboardActions: KeyboardActions,
    inputTextStyle: TextStyle,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .border(
                width = 1.dp,
                color = LoginFieldBorderColor,
                shape = RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = if (focusRequester != null) {
                Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
            } else {
                Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
            },
            textStyle = inputTextStyle,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = keyboardActions,
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = TextStyle(
                            color = LoginSecondaryTextColor,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                    )
                }
                innerTextField()
            },
        )
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
private fun LoginPrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .testTag("login_primary_button")
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = LoginPrimaryTextColor,
            contentColor = Color.White,
            disabledContainerColor = LoginDisabledButtonColor,
            disabledContentColor = Color.White,
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            disabledElevation = 0.dp,
        ),
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}
