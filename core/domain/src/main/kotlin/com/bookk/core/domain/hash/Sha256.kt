package com.bookk.core.domain.hash

import java.security.MessageDigest

fun ByteArray.sha256Hex(): String {
    return MessageDigest.getInstance("SHA-256").digest(this).toHexString()
}
