package library.encryption.impl

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.WrappedKey
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

internal class MasterKeyWrapperTest {

    private class SutFixture {
        val masterKey = MasterKey.fromBase64(version = 1, encoded = randomBase64Key())
        val sut = MasterKeyWrapper(masterKey, purpose = "cache-key")
        val ownerId = Uuid.random()
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
    }

    @Test
    fun `should unwrap a key it wrapped`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val wrapped = fixture.sut.wrap(fixture.ownerId, fixture.key)

        then()
        assertArrayEquals(fixture.key, fixture.sut.unwrap(fixture.ownerId, wrapped))
    }

    @Test
    fun `should store neither the key nor anything containing it in the clear`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val wrapped = fixture.sut.wrap(fixture.ownerId, fixture.key)

        then()
        val plainKey = fixture.key.asList()
        assertFalse(wrapped.bytes.asList().windowed(plainKey.size).any { it == plainKey })
        assertEquals(fixture.masterKey.version, wrapped.masterKeyVersion)
        assertEquals(fixture.key.size + WrappedKey.OVERHEAD_BYTES, wrapped.bytes.size)
    }

    @Test
    fun `should refuse a key wrapped for another owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val wrapped = fixture.sut.wrap(fixture.ownerId, fixture.key)

        whenn()
        val result = runCatching { fixture.sut.unwrap(Uuid.random(), wrapped) }

        then()
        assertTrue(result.exceptionOrNull() is AEADBadTagException) { result.toString() }
    }

    @Test
    fun `should refuse a key wrapped for another purpose`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val wrapped = MasterKeyWrapper(fixture.masterKey, purpose = "other").wrap(fixture.ownerId, fixture.key)

        whenn()
        val result = runCatching { fixture.sut.unwrap(fixture.ownerId, wrapped) }

        then()
        assertTrue(result.exceptionOrNull() is AEADBadTagException) { result.toString() }
    }

    @Test
    fun `should refuse a subject key the master key wrapped for the same id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subjectKey = fixture.masterKey.wrap(fixture.ownerId, randomSecretKey())

        whenn()
        val result = runCatching { fixture.sut.unwrap(fixture.ownerId, WrappedKey(subjectKey, masterKeyVersion = 1)) }

        then()
        assertTrue(result.exceptionOrNull() is AEADBadTagException) { result.toString() }
    }

    @Test
    fun `should refuse a key wrapped by another master key`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val other = MasterKeyWrapper(MasterKey.fromBase64(version = 1, encoded = randomBase64Key()), "cache-key")
        val wrapped = other.wrap(fixture.ownerId, fixture.key)

        whenn()
        val result = runCatching { fixture.sut.unwrap(fixture.ownerId, wrapped) }

        then()
        assertTrue(result.exceptionOrNull() is AEADBadTagException) { result.toString() }
    }

    @Test
    fun `should refuse a key wrapped by another master key version`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val wrapped = fixture.sut.wrap(fixture.ownerId, fixture.key)

        whenn()
        val result =
            runCatching { fixture.sut.unwrap(fixture.ownerId, WrappedKey(wrapped.bytes, masterKeyVersion = 2)) }

        then()
        assertTrue(result.exceptionOrNull() is IllegalStateException) { result.toString() }
    }

    @Test
    fun `should keep wrapping subject keys with the associated data stored keys were written with`() = runUnitTest {
        given()
        val encodedMasterKey = randomBase64Key()
        val masterKey = MasterKey.fromBase64(version = 1, encoded = encodedMasterKey)
        val subjectId = Uuid.random()
        val subjectKey = randomSecretKey()

        whenn()
        val wrapped = masterKey.wrap(subjectId, subjectKey)

        then()
        val associatedData = subjectId.toByteArray() + ByteBuffer.allocate(Int.SIZE_BYTES).putInt(1).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val masterKeySpec = SecretKeySpec(Base64.decode(encodedMasterKey), "AES")
        cipher.init(Cipher.DECRYPT_MODE, masterKeySpec, GCMParameterSpec(128, wrapped.copyOfRange(0, 12)))
        cipher.updateAAD(associatedData)
        assertArrayEquals(subjectKey.encoded, cipher.doFinal(wrapped.copyOfRange(12, wrapped.size)))
    }
}
