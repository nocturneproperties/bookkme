package library.encryption

import kotlin.uuid.Uuid

interface KeyWrapper {
    fun wrap(ownerId: Uuid, key: ByteArray): WrappedKey

    fun unwrap(ownerId: Uuid, wrapped: WrappedKey): ByteArray
}

class WrappedKey(
    val bytes: ByteArray,
    val masterKeyVersion: Int,
) {
    companion object {
        const val OVERHEAD_BYTES = 28
    }
}
