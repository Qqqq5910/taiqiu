package com.apk.claw.android.v2.feature.template

sealed interface V2TemplateAction {
    data object PrimaryButtonClicked : V2TemplateAction
    data class InputChanged(val value: String) : V2TemplateAction
}
