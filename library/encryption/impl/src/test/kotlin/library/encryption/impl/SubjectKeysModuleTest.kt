package library.encryption.impl

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import library.encryption.BlindIndex
import library.encryption.MissingKeys
import library.encryption.SubjectKeys
import library.encryption.impl.di.blindIndex
import library.encryption.impl.di.subjectKeys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.nio.file.Files
import kotlin.io.path.writeText

internal class SubjectKeysModuleTest {

    private class SutFixture(environment: Map<String, String>) {
        private val keys = module {
            single<MeterRegistry> { SimpleMeterRegistry() }
            scope(SCOPE) { subjectKeys("test_keys", environment::get) }
        }
        private val koin = koinApplication { modules(keys) }.koin
        val scope = koin.createScope("keys", SCOPE)
    }

    private fun fileWith(text: String): String {
        return "${Files.createTempFile("key", ".txt").apply { writeText(text) }}"
    }

    private fun Result<*>.mentions(text: String): Boolean {
        val causes = generateSequence(exceptionOrNull()) { it.cause }
        return causes.any { it.message.orEmpty().contains(text) }
    }

    @Test
    fun `should provide the subject keys, the blind index and the missing key report in the service's scope`() =
        runUnitTest {
            given()
            val fixture = SutFixture(CONFIGURED)

            whenn()
            val resolved = runCatching {
                listOf(
                    fixture.scope.get<SubjectKeys>(),
                    fixture.scope.get<BlindIndex>(),
                    fixture.scope.get<MissingKeys>(),
                )
            }

            then()
            assertTrue(resolved.isSuccess) { resolved.toString() }
        }

    @Test
    fun `should read both keys from files when their variables aren't set`() = runUnitTest {
        given()
        val files = CONFIGURED.map { (variable, key) -> "${variable}_FILE" to fileWith("$key\n") }.toMap()
        val fromFiles = SutFixture(files)
        val fromVariables = SutFixture(CONFIGURED)

        whenn()
        val keys = runCatching { fromFiles.scope.get<SubjectKeys>() }
        val index = fromFiles.scope.get<BlindIndex>().of("42")

        then()
        assertTrue(keys.isSuccess) { keys.toString() }
        assertEquals(fromVariables.scope.get<BlindIndex>().of("42"), index)
    }

    @Test
    fun `should prefer a variable over its file`() = runUnitTest {
        given()
        val another = "${BLIND_INDEX_KEY}_FILE" to fileWith(randomBase64Key())
        val fixture = SutFixture(CONFIGURED + another)

        whenn()
        val index = fixture.scope.get<BlindIndex>().of("42")

        then()
        assertEquals(SutFixture(CONFIGURED).scope.get<BlindIndex>().of("42"), index)
    }

    @Test
    fun `should name the missing master key variable`() = runUnitTest {
        given()
        val fixture = SutFixture(CONFIGURED - MASTER_KEY)

        whenn()
        val resolved = runCatching { fixture.scope.get<SubjectKeys>() }

        then()
        assertTrue(resolved.mentions(MASTER_KEY)) { resolved.toString() }
    }

    @Test
    fun `should refuse a master key that is not 256 bits`() = runUnitTest {
        given()
        val fixture = SutFixture(CONFIGURED + (MASTER_KEY to randomBase64Key(bytes = 16)))

        whenn()
        val resolved = runCatching { fixture.scope.get<SubjectKeys>() }

        then()
        assertTrue(resolved.mentions(MASTER_KEY)) { resolved.toString() }
    }

    @Test
    fun `should name the missing blind index key variable`() = runUnitTest {
        given()
        val fixture = SutFixture(CONFIGURED - BLIND_INDEX_KEY)

        whenn()
        val resolved = runCatching { fixture.scope.get<BlindIndex>() }

        then()
        assertTrue(resolved.mentions(BLIND_INDEX_KEY)) { resolved.toString() }
    }

    @Test
    fun `should refuse a blind index key that is not valid Base64`() = runUnitTest {
        given()
        val fixture = SutFixture(CONFIGURED + (BLIND_INDEX_KEY to "not base64 !"))

        whenn()
        val resolved = runCatching { fixture.scope.get<BlindIndex>() }

        then()
        assertTrue(resolved.mentions(BLIND_INDEX_KEY)) { resolved.toString() }
    }

    @Test
    fun `should provide the blind index alone without the master key`() = runUnitTest {
        given()
        val koin = koinApplication {
            modules(module { scope(SCOPE) { blindIndex(mapOf(BLIND_INDEX_KEY to randomBase64Key())::get) } })
        }.koin
        val scope = koin.createScope("index", SCOPE)

        whenn()
        val index = scope.get<BlindIndex>()

        then()
        assertEquals(index.of("42"), index.of("42"))
    }

    private companion object {
        val SCOPE = named("SubjectKeysModuleTestScope")
        const val MASTER_KEY = "APPLICATION_SUBJECT_MASTER_KEY"
        const val BLIND_INDEX_KEY = "APPLICATION_BLIND_INDEX_KEY"
        val CONFIGURED = mapOf(MASTER_KEY to randomBase64Key(), BLIND_INDEX_KEY to randomBase64Key())
    }
}
