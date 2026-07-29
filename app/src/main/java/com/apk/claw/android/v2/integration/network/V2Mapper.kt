package com.apk.claw.android.v2.integration.network

interface V2Mapper<in Input, out Output> {
    fun map(input: Input): Output
}
