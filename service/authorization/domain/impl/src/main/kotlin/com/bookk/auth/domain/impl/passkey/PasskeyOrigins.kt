package com.bookk.auth.domain.impl.passkey

private const val PASSKEY_ORIGINS = "APPLICATION_PASSKEY_ORIGINS"

fun requirePasskeyOrigins(environment: (String) -> String? = System::getenv) {
    PasskeyOrigins.from(environment)
}

internal class PasskeyOrigins(val values: Set<String>) {
    companion object {
        fun from(environment: (String) -> String?): PasskeyOrigins {
            val listed = environment(PASSKEY_ORIGINS).orEmpty().split(",")
            val values = listed.map(String::trim).filter(String::isNotEmpty).toSet()
            check(values.isNotEmpty()) { "$PASSKEY_ORIGINS is missing, so no app or web page could use a passkey" }
            return PasskeyOrigins(values)
        }
    }
}
