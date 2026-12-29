package com.bookk.core.service

import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.repository.CacheIdempotentResponseRepository
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import library.idempotency.IdempotencyErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class IdempotencyTest {

    private class SutFixture {
        val repository = CacheIdempotentResponseRepository(InMemoryCacheClient())
        val firstUserId = Uuid.random()
        val secondUserId = Uuid.random()
        val userIdsByToken = mapOf(
            "first" to firstUserId,
            "first-refreshed" to firstUserId,
            "second" to secondUserId,
        )
        val slowCallStarted = CompletableDeferred<Unit>()
        val slowCallMayFinish = CompletableDeferred<Unit>()
        var calls = 0
    }

    @Test
    fun `should replay the stored response to the same user`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first")
        val repeated = sendThing(token = "first")

        then()
        assertEquals("response 1", repeated.bodyAsText())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should replay the stored response to the same user after a token refresh`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first")
        val repeated = sendThing(token = "first-refreshed")

        then()
        assertEquals("response 1", repeated.bodyAsText())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should replay a protobuf response the client can read`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        val first = sendThing(token = "first", path = "/api/protobuf")
        val repeated = sendThing(token = "first", path = "/api/protobuf")

        then()
        assertEquals(first.headers[HttpHeaders.ContentType], repeated.headers[HttpHeaders.ContentType])
        assertEquals(first.body<SimpleServerError>(), repeated.body<SimpleServerError>())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should replay a text response as text`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first", path = "/api/missing")
        val repeated = sendThing(token = "first", path = "/api/missing")

        then()
        assertEquals(HttpStatusCode.NotFound, repeated.status)
        assertEquals("text/plain; charset=UTF-8", repeated.headers[HttpHeaders.ContentType])
        assertEquals("Not found", repeated.bodyAsText())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should replay the parameters of the content type`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first", path = "/api/csv")
        val repeated = sendThing(token = "first", path = "/api/csv")

        then()
        assertEquals("text/csv; charset=UTF-8", repeated.headers[HttpHeaders.ContentType])
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should run the request of another user who sends the same key`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first")
        val other = sendThing(token = "second")

        then()
        assertEquals("response 2", other.bodyAsText())
        assertEquals(2, fixture.calls)
    }

    @Test
    fun `should not replay a stored response without a valid token`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first")
        val withoutToken = sendThing(token = null)
        val withInvalidToken = sendThing(token = "expired")

        then()
        assertEquals(HttpStatusCode.Unauthorized, withoutToken.status)
        assertEquals(HttpStatusCode.Unauthorized, withInvalidToken.status)
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should run the request with a valid token after the same key was refused`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "expired")
        val authorized = sendThing(token = "first")

        then()
        assertEquals(HttpStatusCode.OK, authorized.status)
        assertEquals("response 1", authorized.bodyAsText())
    }

    @Test
    fun `should run every request of a public route`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = null, path = "/api/public")
        val repeated = sendThing(token = null, path = "/api/public")

        then()
        assertEquals("response 2", repeated.bodyAsText())
        assertEquals(2, fixture.calls)
    }

    @Test
    fun `should replay the stored response of an internal route`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = null, path = "/api/internal/things")
        val repeated = sendThing(token = null, path = "/api/internal/things")

        then()
        assertEquals("response 1", repeated.bodyAsText())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should refuse a key repeated with another body`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first", body = "one")
        val repeated = sendThing(token = "first", body = "two")

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, repeated.status)
        assertEquals(IdempotencyErrorCodes.IDEMPOTENCY_KEY_REUSED, repeated.body<SimpleServerError>().errorCode)
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should still replay the stored response after the key was refused for another body`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first", body = "one")
        sendThing(token = "first", body = "two")
        val repeated = sendThing(token = "first", body = "one")

        then()
        assertEquals("response 1", repeated.bodyAsText())
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should refuse a key repeated with another body while the first request is running`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        val (sameBody, otherBody) = coroutineScope {
            val first = async { sendThing(token = "first", path = "/api/slow", body = "one") }
            fixture.slowCallStarted.await()
            val same = sendThing(token = "first", path = "/api/slow", body = "one")
            val other = sendThing(token = "first", path = "/api/slow", body = "two")
            fixture.slowCallMayFinish.complete(Unit)
            first.await()
            same to other
        }

        then()
        assertEquals(HttpStatusCode.Conflict, sameBody.status)
        assertEquals(HttpStatusCode.UnprocessableEntity, otherBody.status)
        assertEquals(1, fixture.calls)
    }

    @Test
    fun `should pass the whole body to the route`() = routeTest {
        given()
        val fixture = SutFixture()
        val body = "body".repeat(50_000)
        serve(fixture)

        whenn()
        val response = sendThing(token = "first", path = "/api/echo", body = body)

        then()
        assertEquals(body, response.bodyAsText())
    }

    @Test
    fun `should run the request again after a server error`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        val failed = sendThing(token = "first", path = "/api/recovering")
        val repeated = sendThing(token = "first", path = "/api/recovering")

        then()
        assertEquals(HttpStatusCode.InternalServerError, failed.status)
        assertEquals(HttpStatusCode.OK, repeated.status)
        assertEquals(2, fixture.calls)
    }

    @Test
    fun `should replay the error of a request that failed with an exception`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        sendThing(token = "first", path = "/api/failing")
        val repeated = sendThing(token = "first", path = "/api/failing")

        then()
        assertEquals(HttpStatusCode.BadRequest, repeated.status)
        assertEquals(1, fixture.calls)
    }

    private fun ApplicationTestBuilder.serve(fixture: SutFixture) {
        setupApplication(
            extension = {
                installIdempotency(fixture.repository)
                install(Authentication) {
                    bearer {
                        authenticate { credential ->
                            fixture.userIdsByToken[credential.token]?.let { userId ->
                                AppPrincipal(Uuid.random(), userId, Uuid.random())
                            }
                        }
                    }
                }
            },
            diModule = module { },
            routeUnderTest = {
                authenticate {
                    post("/api/things") { call.respondText("response ${++fixture.calls}") }
                    post("/api/echo") { call.respondBytes(call.receive<ByteArray>()) }
                    post("/api/protobuf") { call.respond(SimpleServerError(++fixture.calls, "response")) }
                    post("/api/missing") {
                        fixture.calls++
                        call.respond(HttpStatusCode.NotFound, "Not found")
                    }
                    post("/api/csv") {
                        fixture.calls++
                        call.respondBytes("a;b".encodeToByteArray(), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
                    }
                    post("/api/failing") {
                        fixture.calls++
                        throw BadRequestException("Invalid body")
                    }
                    post("/api/recovering") {
                        val status = if (++fixture.calls == 1) HttpStatusCode.InternalServerError else HttpStatusCode.OK
                        call.respond(status)
                    }
                    post("/api/slow") {
                        fixture.calls++
                        fixture.slowCallStarted.complete(Unit)
                        fixture.slowCallMayFinish.await()
                        call.respond(HttpStatusCode.OK)
                    }
                }
                post("/api/public") { call.respondText("response ${++fixture.calls}") }
                post("/api/internal/things") { call.respondText("response ${++fixture.calls}") }
            },
        )
    }

    private suspend fun ApplicationTestBuilder.sendThing(
        token: String?,
        path: String = "/api/things",
        body: String = "body",
    ): HttpResponse {
        return createTestClient().post(path) {
            header("Idempotency-Key", "key")
            token?.let(::bearerAuth)
            setBody(body.encodeToByteArray())
        }
    }
}
