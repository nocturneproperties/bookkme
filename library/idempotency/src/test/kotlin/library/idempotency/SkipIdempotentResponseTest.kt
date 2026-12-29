package library.idempotency

import com.bookk.core.test.TestHolder
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

internal class SkipIdempotentResponseTest {

    private class SutFixture {
        val repository = RecordingResponseRepository()
        var calls = 0
    }

    @Test
    fun `should store the response of a call that doesn't skip it`() = idempotencyTest { fixture ->
        given()
        serve(fixture, skip = false)

        whenn()
        client.post("/names") { header(IDEMPOTENCY_KEY, "key") }

        then()
        assertEquals(listOf("$CALLER POST /names"), fixture.repository.stored)
        assertTrue(fixture.repository.released.isEmpty())
    }

    @Test
    fun `should release instead of storing the response of a call that skips it`() = idempotencyTest { fixture ->
        given()
        serve(fixture, skip = true)

        whenn()
        client.post("/names") { header(IDEMPOTENCY_KEY, "key") }

        then()
        assertTrue(fixture.repository.stored.isEmpty())
        assertEquals(listOf("$CALLER POST /names"), fixture.repository.released)
    }

    @Test
    fun `should run a skipped call again for a repeated key`() = idempotencyTest { fixture ->
        given()
        serve(fixture, skip = true)

        whenn()
        client.post("/names") { header(IDEMPOTENCY_KEY, "key") }
        val repeated = client.post("/names") { header(IDEMPOTENCY_KEY, "key") }

        then()
        assertEquals(2, fixture.calls)
        assertEquals("Olena 2", repeated.bodyAsText())
    }

    private fun ApplicationTestBuilder.serve(fixture: SutFixture, skip: Boolean) {
        application {
            install(IdempotencyPlugin) {
                idempotentResponseRepository = fixture.repository
                cleanUpWorkerEnabled = false
                callerIdentity = { CALLER }
            }
            routing {
                post("/names") {
                    fixture.calls++
                    if (skip) call.skipIdempotentResponse()
                    call.respondText("Olena ${fixture.calls}")
                }
            }
        }
    }

    private fun idempotencyTest(body: suspend ApplicationTestBuilder.(SutFixture) -> Unit) {
        val context = TestHolder()
        runUnitTest(context) {
            testApplication(context) {
                body(SutFixture())
            }
        }
    }

    private class RecordingResponseRepository : IdempotentResponseRepository {
        private val responses = mutableMapOf<String, ByteArray?>()
        val stored = mutableListOf<String>()
        val released = mutableListOf<String>()

        override suspend fun storeResponse(
            resource: String,
            idempotencyKey: IdempotencyKey,
            requestHash: String,
            response: ByteArray,
        ) {
            stored += resource
            responses["$resource $idempotencyKey"] = response
        }

        override suspend fun getResponseOrLock(
            resource: String,
            idempotencyKey: IdempotencyKey,
            lock: IdempotencyLock,
        ): IdempotencyResponse? {
            val key = "$resource $idempotencyKey"
            if (key !in responses) {
                responses[key] = null
                return null
            }
            val response = responses[key]
            return IdempotencyResponse(isInProgress = response == null, lock.requestHash, response ?: ByteArray(0))
        }

        override suspend fun release(resource: String, idempotencyKey: IdempotencyKey, lock: IdempotencyLock) {
            released += resource
            responses.remove("$resource $idempotencyKey")
        }

        override suspend fun deleteExpiredResponses(lastValidDate: OffsetDateTime) {
            return
        }
    }

    private companion object {
        const val IDEMPOTENCY_KEY = "Idempotency-Key"
        const val CALLER = "caller"
    }
}
