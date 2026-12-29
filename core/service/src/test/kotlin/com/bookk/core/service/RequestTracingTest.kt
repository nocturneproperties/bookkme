package com.bookk.core.service

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.repository.CacheIdempotentResponseRepository
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import com.bookk.core.trace.TraceHeaders
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import org.slf4j.LoggerFactory
import kotlin.uuid.Uuid

internal class RequestTracingTest {

    private class SutFixture {
        val userId = Uuid.random()
        private val appender = ListAppender<ILoggingEvent>()
        private val rootLogger = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger

        suspend fun logged(block: suspend () -> Unit): List<ILoggingEvent> {
            appender.start()
            rootLogger.addAppender(appender)
            try {
                block()
            } finally {
                rootLogger.detachAppender(appender)
            }
            return appender.list.toList()
        }
    }

    @Test
    fun `should answer with the id of the trace the request ran in`() = routeTest {
        given()
        serve(SutFixture())

        whenn()
        val responses = List(2) { client.get("/api/trace") }

        then()
        val traces = responses.map { Trace.parse(it.bodyAsText()) }
        assertEquals(responses.map { it.traceId() }, traces.map { it?.id })
        assertNotEquals(traces[0]?.id, traces[1]?.id)
        assertTrue(traces.all { it?.step.orEmpty().startsWith("request:") && it?.cause == null }) { "$traces" }
    }

    @Test
    fun `should never take a trace from outside`() = routeTest {
        given()
        val sent = Trace.start("request:1")
        serve(SutFixture())

        whenn()
        val response = client.get("/api/trace") {
            header(TraceHeaders.INTERNAL_TRACE, "$sent")
            header(TraceHeaders.TRACE_ID, sent.id)
        }

        then()
        assertNotEquals(sent.id, response.traceId())
    }

    @Test
    fun `should continue the trace of the service that calls`() = routeTest {
        given()
        val sent = Trace.start("event:1")
        serve(SutFixture())

        whenn()
        val continued = client.get("/api/internal/trace") { header(TraceHeaders.INTERNAL_TRACE, "$sent") }
        val unreadable = client.get("/api/internal/trace") { header(TraceHeaders.INTERNAL_TRACE, "not a trace") }

        then()
        val trace = Trace.parse(continued.bodyAsText())
        assertEquals(sent.id to "event:1", trace?.id to trace?.cause)
        assertEquals(sent.id, continued.traceId())
        assertEquals(Trace.parse(unreadable.bodyAsText())?.id, unreadable.traceId())
    }

    @Test
    fun `should never mix the traces of requests handled at the same time`() = routeTest {
        given()
        serve(SutFixture())

        whenn()
        val responses = coroutineScope {
            List(50) { async(Dispatchers.Default) { client.get("/api/slow_trace") } }.awaitAll()
        }

        then()
        val answered = responses.map { response -> response.bodyAsText().split(",").toSet() }
        assertEquals(responses.map { setOf(it.traceId()) }, answered)
        assertEquals(50, answered.distinct().size)
    }

    @Test
    fun `should say in the request line who sent it`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)

        whenn()
        val events = fixture.logged {
            client.get("/api/trace")
            client.get("/api/signed_in") { bearerAuth("valid") }
            client.get("/api/internal/trace") { header(HttpHeaders.UserAgent, "business") }
            client.get("/api/internal/trace") { header(HttpHeaders.UserAgent, "anna@example.com") }
            client.get("/metrics")
        }

        then()
        assertEquals(
            listOf(
                "[200 OK], GET /api/trace, by anonymous",
                "[200 OK], GET /api/signed_in, by user:${fixture.userId}",
                "[200 OK], GET /api/internal/trace, by internal:business",
                "[200 OK], GET /api/internal/trace, by internal:unknown",
                "[200 OK], GET /metrics",
            ),
            events.map { it.formattedMessage }.filter { it.startsWith("[") },
        )
    }

    @Test
    fun `should have the trace on the request line and on the line of an unhandled error`() = routeTest {
        given()
        val fixture = SutFixture()
        serve(fixture)
        val responses = mutableListOf<HttpResponse>()

        whenn()
        val events = fixture.logged {
            responses += client.get("/api/failing")
            responses += client.get("/api/missing")
        }

        then()
        val (failed, missing) = responses
        assertEquals(HttpStatusCode.InternalServerError, failed.status)
        assertEquals(HttpStatusCode.NotFound, missing.status)
        val error = events.single { it.throwableProxy?.message == "boom" }
        assertEquals(failed.traceId(), error.traceId())
        val requestLines = events.filter { it.formattedMessage.startsWith("[") }
        assertEquals(responses.map { it.traceId() }, requestLines.map { it.traceId() }) { "$requestLines" }
    }

    @Test
    fun `should give a replayed response the id of its own request`() = routeTest {
        given()
        serve(SutFixture())

        whenn()
        val (first, repeated) = List(2) {
            client.post("/api/things") {
                bearerAuth("valid")
                header("Idempotency-Key", "key")
            }
        }

        then()
        assertEquals(first.bodyAsText(), repeated.bodyAsText())
        assertEquals(1, repeated.headers.getAll(TraceHeaders.TRACE_ID)?.size)
        assertNotEquals(first.traceId(), repeated.traceId())
    }

    private fun ApplicationTestBuilder.serve(fixture: SutFixture) {
        setupApplication(
            extension = {
                installRequestTracing()
                installRequestLogging()
                installIdempotency(CacheIdempotentResponseRepository(InMemoryCacheClient()))
                install(Authentication) {
                    bearer {
                        authenticate { AppPrincipal(Uuid.random(), fixture.userId, Uuid.random()) }
                    }
                }
            },
            diModule = module { },
            routeUnderTest = {
                get("/metrics") { call.respondText("") }
                get("/api/trace") { call.respondText("${Trace.current()}") }
                get("/api/internal/trace") { call.respondText("${Trace.current()}") }
                get("/api/failing") { error("boom") }
                get("/api/slow_trace") {
                    val ids = List(10) {
                        delay(1)
                        withContext(Dispatchers.IO) { Trace.current()?.id }
                    }
                    call.respondText(ids.joinToString(","))
                }
                authenticate {
                    get("/api/signed_in") { call.respondText("") }
                    post("/api/things") { call.respondText("${Trace.current()}") }
                }
            },
        )
    }

    private fun HttpResponse.traceId(): String? {
        return headers[TraceHeaders.TRACE_ID]
    }

    private fun ILoggingEvent.traceId(): String? {
        return Trace.parse(mdcPropertyMap[Trace.LOG_KEY])?.id
    }
}
