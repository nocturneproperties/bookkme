package com.bookk.auth.domain.api.cachekey.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
class CacheKey(
    @ProtoNumber(1) val key: ByteArray,
) {
    companion object {
        const val SIZE_BYTES = 32

        fun stub(key: ByteArray = ByteArray(SIZE_BYTES) { it.toByte() }): CacheKey {
            return CacheKey(key)
        }
    }
}
