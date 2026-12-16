package library.encryption.impl

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

internal class MasterKey private constructor(val version: Int, private val key: SecretKey) {

    fun wrap(subjectId: Uuid, subjectKey: SecretKey): ByteArray {
        return seal(subjectId, subjectKey.encoded, context = ByteArray(0))
    }

    fun unwrap(stored: StoredSubjectKey.Live): SecretKey {
        val plain = open(stored.subjectId, stored.masterKeyVersion, stored.wrappedKey, context = ByteArray(0))
        return SecretKeySpec(plain, ALGORITHM)
    }

    fun seal(ownerId: Uuid, plain: ByteArray, context: ByteArray): ByteArray {
        val iv = ByteArray(IV_LENGTH_BYTES).also(random::nextBytes)
        return iv + AesGcm.seal(key, iv, plain, associatedData(ownerId, context))
    }

    fun open(ownerId: Uuid, wrappedVersion: Int, wrapped: ByteArray, context: ByteArray): ByteArray {
        check(wrappedVersion == version) {
            "The key of $ownerId is wrapped by master key version $wrappedVersion, not $version"
        }
        val iv = wrapped.copyOfRange(0, IV_LENGTH_BYTES)
        val sealed = wrapped.copyOfRange(IV_LENGTH_BYTES, wrapped.size)
        return AesGcm.open(key, iv, sealed, associatedData(ownerId, context))
    }

    private fun associatedData(ownerId: Uuid, context: ByteArray): ByteArray {
        val versionBytes = ByteBuffer.allocate(Int.SIZE_BYTES).putInt(version).array()
        return ownerId.toByteArray() + versionBytes + context
    }

    companion object {
        const val KEY_LENGTH_BYTES = 32
        const val ALGORITHM = "AES"
        private const val IV_LENGTH_BYTES = 12
        private val random = SecureRandom()

        fun fromBase64(version: Int, encoded: String): MasterKey {
            val bytes = Base64.decode(encoded)
            require(bytes.size == KEY_LENGTH_BYTES) {
                "The master key must be $KEY_LENGTH_BYTES bytes, not ${bytes.size}"
            }
            return MasterKey(version, SecretKeySpec(bytes, ALGORITHM))
        }
    }
}
