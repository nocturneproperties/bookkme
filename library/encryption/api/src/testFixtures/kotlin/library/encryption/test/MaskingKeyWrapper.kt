package library.encryption.test

import library.encryption.KeyWrapper
import library.encryption.WrappedKey
import kotlin.experimental.xor
import kotlin.uuid.Uuid

class MaskingKeyWrapper(private val masterKeyVersion: Int = 1) : KeyWrapper {
    override fun wrap(ownerId: Uuid, key: ByteArray): WrappedKey {
        return WrappedKey(ownerId.toByteArray() + mask(key), masterKeyVersion)
    }

    override fun unwrap(ownerId: Uuid, wrapped: WrappedKey): ByteArray {
        val owner = wrapped.bytes.copyOfRange(0, Uuid.SIZE_BYTES)
        check(owner.contentEquals(ownerId.toByteArray())) { "The key was wrapped for another owner" }
        return mask(wrapped.bytes.copyOfRange(Uuid.SIZE_BYTES, wrapped.bytes.size))
    }

    private fun mask(bytes: ByteArray): ByteArray {
        return ByteArray(bytes.size) { bytes[it] xor MASK }
    }

    private companion object {
        const val MASK: Byte = 0x5A
    }
}
