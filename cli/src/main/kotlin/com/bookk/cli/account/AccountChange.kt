package com.bookk.cli.account

import kotlin.uuid.Uuid

internal data class AccountChange(val email: String, val account: Uuid, val request: Int) {
    fun fields(): Map<String, String> {
        return mapOf("email" to email, "account" to account.toHexString(), "request" to "$request")
    }
}
