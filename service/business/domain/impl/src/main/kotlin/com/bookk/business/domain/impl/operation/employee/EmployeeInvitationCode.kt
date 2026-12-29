package com.bookk.business.domain.impl.operation.employee

import com.bookk.core.domain.hash.sha256Hex
import java.security.SecureRandom

internal object EmployeeInvitationCode {
    private const val LENGTH = 8
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    private val secureRandom = SecureRandom()

    fun generate(): String = buildString {
        repeat(LENGTH) {
            append(ALPHABET[secureRandom.nextInt(ALPHABET.length)])
        }
    }

    fun hash(code: String): String {
        return code.toByteArray().sha256Hex()
    }
}
