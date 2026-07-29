package com.apk.claw.android.v2.integration.login

import com.apk.claw.android.v2.integration.login.model.LoginSession

interface LoginSessionStore {
    fun save(session: LoginSession)
    fun read(): LoginSession?
    fun clear()
}
