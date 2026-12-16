package library.encryption.impl

import library.encryption.KeyWrapper
import library.encryption.WrappedKey
import kotlin.uuid.Uuid

internal class MasterKeyWrapper(
    private val masterKey: MasterKey,
    purpose: String,
) : KeyWrapper {
    private val context = "$CONTEXT_PREFIX$purpose".encodeToByteArray()

    override fun wrap(ownerId: Uuid, key: ByteArray): WrappedKey {
        return WrappedKey(masterKey.seal(ownerId, key, context), masterKey.version)
    }

    override fun unwrap(ownerId: Uuid, wrapped: WrappedKey): ByteArray {
        return masterKey.open(ownerId, wrapped.masterKeyVersion, wrapped.bytes, context)
    }

    private companion object {
        const val CONTEXT_PREFIX = "wrapped-key:"
    }
}
