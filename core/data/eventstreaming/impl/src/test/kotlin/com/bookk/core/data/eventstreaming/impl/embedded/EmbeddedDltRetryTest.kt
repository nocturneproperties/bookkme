package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.spyk
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

internal class EmbeddedDltRetryTest {

    private class SutFixture(
        exhaustedEventDataSourceIn: (
            TransactionManager,
        ) -> InMemoryExhaustedEventDataSource = ::InMemoryExhaustedEventDataSource,
    ) {
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = exhaustedEventDataSourceIn(transactionManager)
        val topicQueueHolder = TopicQueueHolder<String>()
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val producer = EmbeddedEventProducer(topicQueueHolder)
        val consumer = EmbeddedEventConsumer(
            topicQueueHolder = topicQueueHolder,
            protoBuf = protoBuf,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            consumerGroup = "business_group",
        )
    }

    /**
     * `advanceUntilIdle()` deliberately stops early once only `backgroundScope` work is left pending
     * (see `TestScope.backgroundScope` KDoc) — every consumer here runs via `consumer.start(backgroundScope)`,
     * so it never reliably drains a multi-round dlt retry chain. `advanceTimeBy`/`runCurrent` do not have that
     * special case. One hour of virtual time costs nothing real and comfortably covers any attempt count this
     * suite exercises.
     */
    private suspend fun TestScope.advanceThroughRetries() {
        runCurrent()
        advanceTimeBy(1.hours)
        runCurrent()
    }

    @Test
    fun `should retry a failing event through the dlt topic until it succeeds`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val topic = "embedded.dlt.retry.success"
        val attempts = AtomicInteger(0)
        val received = ConcurrentLinkedQueue<KeyedTestEvent>()
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) { event ->
            if (attempts.getAndIncrement() < 2) throw RuntimeException("boom") else received += event
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
        advanceThroughRetries()

        then()
        assertEquals(1, received.size)
        assertEquals(3, attempts.get())
        assertTrue(fixture.exhaustedEventDataSource.findByOriginalTopic(topic).isEmpty())
    }

    @Test
    fun `should wait for the backoff delay before retrying`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val topic = "embedded.dlt.retry.backoff-timing"
        val attempts = AtomicInteger(0)
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw RuntimeException("boom")
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        backgroundScope.launch {
            fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
        }
        runCurrent()

        then()
        assertEquals(1, attempts.get())

        advanceTimeBy(DltRetry.backoffMillis(1).milliseconds - 1.milliseconds)
        runCurrent()
        assertEquals(1, attempts.get())

        advanceTimeBy(2.milliseconds)
        runCurrent()
        assertEquals(2, attempts.get())
    }

    @Test
    fun `should persist an always-failing event to the exhausted store after max attempts`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val topic = "embedded.dlt.retry.exhausted"
        val attempts = AtomicInteger(0)
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw RuntimeException("boom")
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
        advanceThroughRetries()

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        val exhausted = fixture.exhaustedEventDataSource.findByOriginalTopic(topic)
        assertEquals(1, exhausted.size)
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, exhausted.single().attempt)
    }

    @Test
    fun `should retry persisting without re-invoking the business handler when the save fails`() = runUnitTest {
        given()
        val fixture =
            SutFixture { transactionManager ->
                FlakyExhaustedEventDataSource(failuresBeforeSuccess = 2, transactionManager)
            }
        val topic = "embedded.dlt.retry.persist"
        val attempts = AtomicInteger(0)
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw RuntimeException("boom")
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        val logged = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
            advanceThroughRetries()
            log.linesVisibleInProduction("Failed to persist exhausted event for topic: $topic")
        }

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        assertEquals(1, fixture.exhaustedEventDataSource.findByOriginalTopic(topic).size)
        assertEquals(2, logged.size)
        assertTrue(logged.none { "simulated db failure" in it }) { logged.joinToString("\n") }
    }

    @Test
    fun `should isolate retries between two independently registered topics`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val flakyTopic = "embedded.dlt.retry.isolation.flaky"
        val healthyTopic = "embedded.dlt.retry.isolation.healthy"
        val flakyAttempts = AtomicInteger(0)
        val flakyReceived = ConcurrentLinkedQueue<KeyedTestEvent>()
        val healthyReceived = ConcurrentLinkedQueue<KeyedTestEvent>()
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(flakyTopic) { event ->
            if (flakyAttempts.getAndIncrement() < 2) throw RuntimeException("boom") else flakyReceived += event
        }
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(healthyTopic) { event -> healthyReceived += event }
        fixture.consumer.start(backgroundScope)

        whenn()
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-flaky", sequence = 0, topic = flakyTopic))
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-healthy", sequence = 0, topic = healthyTopic))
        advanceThroughRetries()

        then()
        assertEquals(1, healthyReceived.size)
        assertEquals(1, flakyReceived.size)
        assertEquals(3, flakyAttempts.get())
        assertTrue(fixture.exhaustedEventDataSource.findByOriginalTopic(flakyTopic).isEmpty())
        assertTrue(fixture.exhaustedEventDataSource.findByOriginalTopic(healthyTopic).isEmpty())
    }

    @Test
    fun `should retry an event whose handler threw its own cancellation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val topic = "embedded.dlt.retry.cancelled"
        val attempts = AtomicInteger(0)
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw CancellationException("cancelled")
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
        advanceThroughRetries()

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        assertEquals(1, fixture.exhaustedEventDataSource.findByOriginalTopic(topic).size)
    }

    @Test
    fun `should keep retrying a topic after a stray cancellation escapes parking one of its events`() = runUnitTest {
        given()
        val fixture = SutFixture { transactionManager ->
            spyk(InMemoryExhaustedEventDataSource(transactionManager)).apply {
                coEvery { save(any(), any()) } throws CancellationException("stray")
            }
        }
        val topic = "embedded.dlt.retry.stray"
        val flakyAttempts = AtomicInteger(0)
        val received = ConcurrentLinkedQueue<KeyedTestEvent>()
        fixture.consumer.registerReceiver<KeyedTestEvent, String>(topic) { event ->
            when {
                event.entityId == "poison" -> throw RuntimeException("boom")
                flakyAttempts.getAndIncrement() == 0 -> throw RuntimeException("boom once")
                else -> received += event
            }
        }
        fixture.consumer.start(backgroundScope)
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "poison", sequence = 0, topic = topic))
        advanceThroughRetries()

        whenn()
        fixture.producer.publishEncoded(KeyedTestEvent(entityId = "flaky", sequence = 0, topic = topic))
        advanceThroughRetries()

        then()
        coVerify(exactly = 1) { fixture.exhaustedEventDataSource.save(any(), any()) }
        assertEquals(listOf("flaky"), received.map(KeyedTestEvent::entityId))
    }

    @Test
    fun `should log a failing event without its personal data`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = PersonalTestEvent(Uuid.random(), name = "Maria Kovalenko", topic = "embedded.dlt.log.personal")
        fixture.consumer.registerReceiver<PersonalTestEvent, String>(event.topic) {
            throw IllegalStateException("Duplicate entry '${it.name}'")
        }
        fixture.consumer.start(backgroundScope)

        whenn()
        val lines = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.producer.publishEncoded(event)
            advanceThroughRetries()
            log.linesVisibleInProduction(containing = event.topic)
        }

        then()
        val expected = "Error while processing event for topic: ${event.topic}, " +
            "idempotencyKey: ${event.idempotencyKey}, consumer group: business_group. " +
            "Error: java.lang.IllegalStateException"
        assertEquals(List(DltRetry.DEFAULT_MAX_ATTEMPTS) { expected }, lines)
    }
}
