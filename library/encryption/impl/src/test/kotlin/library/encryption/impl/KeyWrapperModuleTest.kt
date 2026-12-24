package library.encryption.impl

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.KeyWrapper
import library.encryption.impl.di.keyWrapper
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class KeyWrapperModuleTest {

    private class SutFixture(environment: Map<String, String>) {
        private val keys = module { scope(SCOPE) { keyWrapper("test", environment::get) } }
        private val koin = koinApplication { modules(keys) }.koin
        val scope = koin.createScope("wrapper", SCOPE)
    }

    @Test
    fun `should provide a key wrapper using the master key in the service's scope`() = runUnitTest {
        given()
        val fixture = SutFixture(mapOf(MASTER_KEY to randomBase64Key()))
        val ownerId = Uuid.random()
        val key = ByteArray(32) { it.toByte() }

        whenn()
        val wrapper = fixture.scope.get<KeyWrapper>()

        then()
        assertArrayEquals(key, wrapper.unwrap(ownerId, wrapper.wrap(ownerId, key)))
    }

    @Test
    fun `should name the missing master key variable`() = runUnitTest {
        given()
        val fixture = SutFixture(emptyMap())

        whenn()
        val resolved = runCatching { fixture.scope.get<KeyWrapper>() }

        then()
        val causes = generateSequence(resolved.exceptionOrNull()) { it.cause }
        assertTrue(causes.any { it.message.orEmpty().contains(MASTER_KEY) }) { resolved.toString() }
    }

    private companion object {
        val SCOPE = named("KeyWrapperModuleTestScope")
        const val MASTER_KEY = "APPLICATION_SUBJECT_MASTER_KEY"
    }
}
