package com.bookk.business.domain.api.business.entity

import java.security.MessageDigest

class LogoImage(val format: LogoFormat, val bytes: ByteArray) {
    fun version(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.toHexString().take(VERSION_LENGTH)
    }

    companion object {
        const val MAX_BYTES = 200 * 1024
        const val MAX_SIZE = 256
        const val VERSION_LENGTH = 16

        fun stub(format: LogoFormat = LogoFormat.PNG, bytes: ByteArray = byteArrayOf(1, 2, 3)): LogoImage {
            return LogoImage(format, bytes)
        }
    }
}

enum class LogoFormat(val contentType: String) {
    PNG("image/png"),
    JPEG("image/jpeg"),
}
