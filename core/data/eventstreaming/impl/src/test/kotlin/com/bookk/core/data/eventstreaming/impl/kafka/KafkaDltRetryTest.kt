package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.uuid.Uuid

internal class KafkaDltRetryTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun startBroker() {
            KafkaTestBroker.servers
        }
    }

    private fun producer() = KafkaEventProducer(
        KafkaTestBroker.servers,
        "dlt-retry-test-${Uuid.random()}",
        KafkaTestBroker.protoBuf,
    )

    private fun consumerGroupFor(topic: String) = "$topic-group"

    private fun prepareTopics(topic: String, consumerGroup: String = consumerGroupFor(topic)) {
        KafkaTestBroker.createTopic(topic, partitions = 1)
        KafkaTestBroker.createTopic(DltRetry.dltTopic(topic, consumerGroup), partitions = 1)
    }

    private fun consumer(
        topic: String,
        transactionManager: TransactionManager = mockedTransactionManager(),
        exhaustedEventDataSource: ExhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager),
    ) = KafkaEventConsumer(
        servers = KafkaTestBroker.servers,
        consumerGroup = consumerGroupFor(topic),
        eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
        protoBuf = KafkaTestBroker.protoBuf,
        dltProducer = producer(),
        exhaustedEventDataSource = exhaustedEventDataSource,
        transactionManager = transactionManager,
    )

    private suspend fun awaitUntil(deadlineMillis: Long = 20_000, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + deadlineMillis
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(100)
    }

    @Test
    fun `should retry a failing event through the dlt topic until it succeeds`() = runIntegrationTest {
        given()
        val topic = "dlt.retry.success.${Uuid.random()}"
        prepareTopics(topic)
        val attempts = AtomicInteger(0)
        val received = ConcurrentLinkedQueue<KeyedTestEvent>()
        val latch = CountDownLatch(1)
        val sut = consumer(topic)
        sut.registerReceiver<KeyedTestEvent, String>(topic) { event ->
            if (attempts.getAndIncrement() < 2) {
                throw RuntimeException("boom")
            } else {
                received += event
                latch.countDown()
            }
        }
        var job: Job? = null

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            latch.await(20, TimeUnit.SECONDS)
        }

        then()
        assertEquals(1, received.size)
        assertEquals(3, attempts.get())
        job?.cancel()
    }

    @Test
    fun `should persist an always-failing event to the exhausted store after max attempts`() = runIntegrationTest {
        given()
        val topic = "dlt.retry.exhausted.${Uuid.random()}"
        prepareTopics(topic)
        val attempts = AtomicInteger(0)
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager)
        val sut = consumer(topic, transactionManager, exhaustedEventDataSource)
        sut.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw RuntimeException("boom")
        }
        var job: Job? = null

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { exhaustedEventDataSource.findByOriginalTopic(topic).isNotEmpty() }
        }

        then()
        val exhausted = exhaustedEventDataSource.findByOriginalTopic(topic)
        assertEquals(1, exhausted.size)
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, exhausted.single().attempt)
        job?.cancel()
    }

    @Test
    fun `should hand an always-failing event to the exhausted store with its plaintext payload`() = runIntegrationTest {
        given()
        val topic = "dlt.retry.personal.${Uuid.random()}"
        prepareTopics(topic)
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager)
        val sut = consumer(topic, transactionManager, exhaustedEventDataSource)
        sut.registerReceiver<PersonalTestEvent, String>(topic) { throw RuntimeException("boom") }
        val event = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = topic)
        var job: Job? = null

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(event)
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { exhaustedEventDataSource.parked().isNotEmpty() }
        }

        then()
        val parked = exhaustedEventDataSource.findByOriginalTopic(topic).single()
        assertEquals(
            event,
            KafkaTestBroker.protoBuf.decodeFromByteArray(PersonalTestEvent.serializer(), parked.payload),
        )
        job?.cancel()
    }

    @Test
    fun `should retry persisting without re-invoking the business handler when the save fails`() = runIntegrationTest {
        given()
        val topic = "dlt.retry.persist.${Uuid.random()}"
        prepareTopics(topic)
        val attempts = AtomicInteger(0)
        val transactionManager = mockedTransactionManager()
        val flakyStore = FlakyExhaustedEventDataSource(failuresBeforeSuccess = 2, transactionManager)
        val sut = consumer(topic, transactionManager, flakyStore)
        sut.registerReceiver<KeyedTestEvent, String>(topic) {
            attempts.incrementAndGet()
            throw RuntimeException("boom")
        }
        var job: Job? = null
        val log = CapturedLog("KafkaEventConsumer")

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { flakyStore.findByOriginalTopic(topic).isNotEmpty() }
        }

        val logged = log.use { it.linesVisibleInProduction("Failed to persist exhausted event for topic: $topic") }

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, attempts.get())
        assertTrue(flakyStore.findByOriginalTopic(topic).isNotEmpty())
        assertEquals(2, logged.size)
        assertTrue(logged.none { "simulated db failure" in it }) { logged.joinToString("\n") }
        job?.cancel()
    }

    @Test
    fun `should isolate retries between two topics on the same consumer`() = runIntegrationTest {
        given()
        val flakyTopic = "dlt.retry.isolation.flaky.${Uuid.random()}"
        val healthyTopic = "dlt.retry.isolation.healthy.${Uuid.random()}"
        prepareTopics(flakyTopic)
        prepareTopics(healthyTopic, consumerGroupFor(flakyTopic))
        val flakyAttempts = AtomicInteger(0)
        val flakyReceived = ConcurrentLinkedQueue<KeyedTestEvent>()
        val healthyReceived = ConcurrentLinkedQueue<KeyedTestEvent>()
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager)
        val sut = consumer(flakyTopic, transactionManager, exhaustedEventDataSource)
        sut.registerReceiver<KeyedTestEvent, String>(flakyTopic) { event ->
            if (flakyAttempts.getAndIncrement() < 2) throw RuntimeException("boom") else flakyReceived += event
        }
        sut.registerReceiver<KeyedTestEvent, String>(healthyTopic) { event -> healthyReceived += event }
        var job: Job? = null

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(KeyedTestEvent(entityId = "entity-flaky", sequence = 0, topic = flakyTopic))
            producer().send(KeyedTestEvent(entityId = "entity-healthy", sequence = 0, topic = healthyTopic))
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { flakyReceived.isNotEmpty() && healthyReceived.isNotEmpty() }
        }

        then()
        assertEquals(1, healthyReceived.size)
        assertEquals(1, flakyReceived.size)
        assertEquals(3, flakyAttempts.get())
        assertTrue(exhaustedEventDataSource.findByOriginalTopic(flakyTopic).isEmpty())
        assertTrue(exhaustedEventDataSource.findByOriginalTopic(healthyTopic).isEmpty())
        job?.cancel()
    }

    @Test
    fun `should deliver a replayed exhausted event through the consumer group's dlt topic`() = runIntegrationTest {
        given()
        val topic = "dlt.retry.replay.${Uuid.random()}"
        prepareTopics(topic)
        val event = KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic)
        val received = ConcurrentLinkedQueue<KeyedTestEvent>()
        val sut = consumer(topic)
        sut.registerReceiver<KeyedTestEvent, String>(topic) { received += it }
        val payload = ParkedPayload.Readable(
            KafkaTestBroker.protoBuf.encodeToByteArray(KeyedTestEvent.serializer(), event),
        )
        val exhausted = ExhaustedEvent.stub(originalTopic = topic, payload = payload)
        var job: Job? = null

        whenn()
        withContext(Dispatchers.IO) {
            job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            sut.replay(exhausted)
            awaitUntil { received.isNotEmpty() }
        }

        then()
        assertEquals(listOf(event), received.toList())
        job?.cancel()
    }

    @Test
    fun `should keep the trace through every retry, parking and a replay`() = runIntegrationTest {
        given()
        val topic = "dlt.trace.${Uuid.random()}"
        prepareTopics(topic)
        val trace = Trace.start("request:1").next("event:1")
        val isBroken = AtomicBoolean(true)
        val traces = ConcurrentLinkedQueue<Trace?>()
        val transactionManager = mockedTransactionManager()
        val parkedEvents = InMemoryExhaustedEventDataSource(transactionManager)
        val sut = consumer(topic, transactionManager, parkedEvents)
        sut.registerReceiver<KeyedTestEvent, String>(topic) {
            traces += Trace.current()
            if (isBroken.get()) error("boom")
        }
        val event = KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic)
        val payload = KafkaTestBroker.protoBuf.encodeToByteArray(KeyedTestEvent.serializer(), event)

        whenn()
        val parked = withContext(Dispatchers.IO) {
            producer().publishAll(listOf(RawRecord(topic, event.partitionKey, payload, trace = trace)))
            val job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { parkedEvents.parked().isNotEmpty() }
            val parked = parkedEvents.parked()
            isBroken.set(false)
            withContext(checkNotNull(parked.single().trace)) { sut.replay(parked.single()) }
            awaitUntil { traces.size > DltRetry.DEFAULT_MAX_ATTEMPTS }
            job.cancel()
            parked
        }

        then()
        assertEquals(listOf(trace), parked.map { it.trace })
        assertEquals(List(DltRetry.DEFAULT_MAX_ATTEMPTS + 1) { trace }, traces.toList())
    }

    @Test
    fun `should give an event sent without a trace its own and keep it for the retries`() = runIntegrationTest {
        given()
        val topic = "dlt.untraced.${Uuid.random()}"
        prepareTopics(topic)
        val traces = ConcurrentLinkedQueue<Trace?>()
        val sut = consumer(topic)
        sut.registerReceiver<KeyedTestEvent, String>(topic) {
            traces += Trace.current()
            error("boom")
        }

        whenn()
        withContext(Dispatchers.IO) {
            producer().send(KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = topic))
            val job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
            awaitUntil { traces.size == DltRetry.DEFAULT_MAX_ATTEMPTS }
            job.cancel()
        }

        then()
        assertEquals(DltRetry.DEFAULT_MAX_ATTEMPTS, traces.size)
        assertEquals(1, traces.toSet().size)
        assertNotNull(traces.first())
    }

    @Test
    fun `should log a failing event without its personal data`() = runIntegrationTest {
        given()
        val topic = "dlt.log.personal.${Uuid.random()}"
        prepareTopics(topic)
        val event = PersonalTestEvent(Uuid.random(), name = "Maria Kovalenko", topic = topic)
        val sut = consumer(topic)
        sut.registerReceiver<PersonalTestEvent, String>(topic) {
            throw IllegalStateException("Duplicate entry '${it.name}'")
        }

        whenn()
        val lines = CapturedLog("KafkaEventConsumer").use { log ->
            withContext(Dispatchers.IO) {
                producer().send(event)
                val job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
                awaitUntil { log.linesVisibleInProduction(topic).size == DltRetry.DEFAULT_MAX_ATTEMPTS }
                job.cancel()
            }
            log.linesVisibleInProduction(containing = topic)
        }

        then()
        val expected = "Error while processing event for topic: $topic, " +
            "idempotencyKey: ${event.idempotencyKey}, consumer group: ${consumerGroupFor(topic)}. " +
            "Error: java.lang.IllegalStateException"
        assertEquals(List(DltRetry.DEFAULT_MAX_ATTEMPTS) { expected }, lines)
    }
}
