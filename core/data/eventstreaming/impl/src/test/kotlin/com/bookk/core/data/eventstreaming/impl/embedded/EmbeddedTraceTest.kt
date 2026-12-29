package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.impl.ExhaustedEventReplayerImpl
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.data.eventstreaming.nextAt
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal class EmbeddedTraceTest {

    private class SutFixture {
        private val transactionManager = mockedTransactionManager()
        private val clock = LaterClock()
        val exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager)
        val topicQueueHolder = TopicQueueHolder<String>()
        val producer = EmbeddedEventProducer(topicQueueHolder)
        val consumer = consumer(GROUP)
        val replayer = ExhaustedEventReplayerImpl(
            consumer = consumer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            meterRegistry = SimpleMeterRegistry(),
            consumerGroup = GROUP,
            clock = clock,
        )
        val traces = ConcurrentLinkedQueue<Trace?>()

        fun consumer(group: String): EmbeddedEventConsumer {
            return EmbeddedEventConsumer(
                topicQueueHolder = topicQueueHolder,
                protoBuf = encodedEventProtoBuf,
                exhaustedEventDataSource = exhaustedEventDataSource,
                transactionManager = transactionManager,
                eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
                consumerGroup = group,
            )
        }

        fun start(scope: CoroutineScope, onEvent: suspend (KeyedTestEvent) -> Unit = {}) {
            consumer.registerReceiver<KeyedTestEvent, String>(TOPIC) {
                traces += Trace.current()
                onEvent(it)
            }
            consumer.start(scope)
        }
    }

    private class LaterClock : Clock {
        override fun now(): Instant {
            return Clock.System.now() + 2.hours
        }
    }

    @Test
    fun `should handle an event in its trace in every service and say which one did`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = event("entity-1")
        val trace = Trace.start("request:1").nextAt(event)
        fixture.start(backgroundScope)
        fixture.consumer("user_group").registerReceiver<KeyedTestEvent, String>(TOPIC) {
            fixture.traces += Trace.current()
        }.start(backgroundScope)

        whenn()
        val logged = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.producer.publishEncoded(event, trace)
            listOf(GROUP, "user_group").flatMap { log.tracesOf("Handled event $TOPIC, consumer group: $it") }
        }

        then()
        assertEquals("event:${event.idempotencyKey}" to "request:1", trace.step to trace.cause)
        assertEquals(listOf(trace, trace), fixture.traces.toList())
        assertEquals(listOf(trace, trace), logged)
    }

    @Test
    fun `should keep the trace through the quick retries, parking and a replay`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = event("entity-1")
        val trace = Trace.start("request:1").nextAt(event)
        var isBroken = true
        fixture.start(backgroundScope) { if (isBroken) error("boom") }

        whenn()
        val failures = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.producer.publishEncoded(event, trace)
            log.tracesOf("Error while processing event for topic: $TOPIC")
        }
        val parked = fixture.exhaustedEventDataSource.parked().map { it.trace }
        isBroken = false
        fixture.replayer.start(backgroundScope)
        runCurrent()
        advanceTimeBy(1.minutes)
        runCurrent()

        then()
        assertEquals(List(DltRetry.DEFAULT_MAX_ATTEMPTS) { trace }, failures)
        assertEquals(listOf(trace), parked)
        assertEquals(List(DltRetry.DEFAULT_MAX_ATTEMPTS + 1) { trace }, fixture.traces.toList())
    }

    @Test
    fun `should park an event it can't decode with its trace`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val trace = Trace.start("request:1").next("event:1")
        val unreadable = RawRecord(TOPIC, null, byteArrayOf(1, 2, 3), trace = trace)
        fixture.start(backgroundScope)

        whenn()
        fixture.producer.publishAll(listOf(unreadable)).single().awaitSettled()

        then()
        assertEquals(listOf(trace), fixture.exhaustedEventDataSource.parked().map { it.trace })
    }

    @Test
    fun `should give an event stored without a trace its own and keep it for the retries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.start(backgroundScope) { error("boom") }

        whenn()
        fixture.producer.publishEncoded(event("entity-1"))

        then()
        val trace = fixture.traces.toSet().single()
        assertNotNull(trace)
        assertNull(trace?.cause)
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, fixture.traces.size)
    }

    @Test
    fun `should never mix the traces of events handled at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val traceByEntity = List(20) { "entity-$it" to Trace.start("request:$it").next("event:$it") }.toMap()
        val seen = ConcurrentLinkedQueue<Pair<String, Trace?>>()
        fixture.start(backgroundScope) { event ->
            delay(10)
            seen += event.entityId to Trace.current()
        }

        whenn()
        traceByEntity
            .map { (entity, trace) -> async { fixture.producer.publishEncoded(event(entity), trace) } }
            .awaitAll()

        then()
        assertEquals(traceByEntity, seen.toMap())
    }

    private fun event(entityId: String): KeyedTestEvent {
        return KeyedTestEvent(entityId = entityId, sequence = 0, topic = TOPIC)
    }

    private companion object {
        const val TOPIC = "embedded.trace"
        const val GROUP = "business_group"
    }
}
