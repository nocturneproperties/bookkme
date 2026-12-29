package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.impl.CapturedLog
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToByteArray
import org.apache.kafka.common.KafkaException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class KafkaUnsettledEventTest {

    companion object {
        @JvmStatic
        @BeforeAll
        fun startBroker() {
            KafkaTestBroker.servers
        }
    }

    private class UnreachableAtFirst(
        private val failures: Int,
        private val delegate: EventStreaming.Producer<String>,
    ) : EventStreaming.Producer<String> {
        val attempts = AtomicInteger(0)

        override suspend fun <T : EventStreaming.Event<String>> send(data: T, kType: KType) {
            if (attempts.getAndIncrement() < failures) throw KafkaException("broker unreachable")
            delegate.send(data, kType)
        }
    }

    private class SutFixture(dltFailures: Int = 0) {
        val topic = "unsettled.${Uuid.random()}"
        val consumerGroup = "$topic-group"
        val producer = KafkaEventProducer(KafkaTestBroker.servers, "unsettled-test", KafkaTestBroker.protoBuf)
        val dltProducer = UnreachableAtFirst(dltFailures, producer)
        val handled = ConcurrentLinkedQueue<KeyedTestEvent>()
        val sut = consumer()

        fun consumer(): KafkaEventConsumer {
            val transactionManager = mockedTransactionManager()
            return KafkaEventConsumer(
                servers = KafkaTestBroker.servers,
                consumerGroup = consumerGroup,
                eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
                protoBuf = KafkaTestBroker.protoBuf,
                dltProducer = dltProducer,
                exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager),
                transactionManager = transactionManager,
            )
        }

        fun createTopics(vararg topics: String) {
            topics.forEach {
                KafkaTestBroker.createTopic(it, partitions = 1)
                KafkaTestBroker.createTopic(DltRetry.dltTopic(it, consumerGroup), partitions = 1)
            }
        }

        fun event(sequence: Int, topic: String = this.topic): KeyedTestEvent {
            return KeyedTestEvent(entityId = "entity-1", sequence = sequence, topic = topic)
        }

        fun failFirstDeliveryOf(event: KeyedTestEvent) {
            val failures = AtomicInteger(0)
            sut.registerReceiver<KeyedTestEvent, String>(event.topic) {
                if (it == event && failures.getAndIncrement() == 0) throw IllegalStateException("boom")
                handled += it
            }
        }

        suspend fun runUntil(consumer: KafkaEventConsumer = sut, condition: suspend () -> Boolean) {
            withContext(Dispatchers.IO) {
                val job = consumer.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
                withTimeoutOrNull(15.seconds) { while (!condition()) delay(100.milliseconds) }
                job.cancelAndJoin()
            }
        }
    }

    @Test
    fun `should deliver an event again when its retry could not be sent to the dlt topic`() = runIntegrationTest {
        given()
        val fixture = SutFixture(dltFailures = 1)
        fixture.createTopics(fixture.topic)
        val events = List(3) { fixture.event(sequence = it) }
        fixture.failFirstDeliveryOf(events.first())
        withContext(Dispatchers.IO) { events.forEach { fixture.producer.send(it) } }

        whenn()
        fixture.runUntil { fixture.handled.size == events.size }

        then()
        assertEquals(events, fixture.handled.toList())
    }

    @Test
    fun `should keep handling other topics while an event cannot be settled`() = runIntegrationTest {
        given()
        val fixture = SutFixture(dltFailures = Int.MAX_VALUE)
        val healthyTopic = "${fixture.topic}.healthy"
        fixture.createTopics(fixture.topic, healthyTopic)
        val healthy = List(3) { fixture.event(sequence = it, topic = healthyTopic) }
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { throw IllegalStateException("boom") }
        fixture.sut.registerReceiver<KeyedTestEvent, String>(healthyTopic) {
            delay(200.milliseconds)
            fixture.handled += it
        }
        withContext(Dispatchers.IO) {
            fixture.producer.send(fixture.event(sequence = 0))
            healthy.forEach { fixture.producer.send(it) }
        }

        whenn()
        fixture.runUntil { fixture.handled.size == healthy.size }

        then()
        assertEquals(healthy, fixture.handled.toList())
    }

    @Test
    fun `should leave an unsettled event to the next consumer after handling later events`() = runIntegrationTest {
        given()
        val fixture = SutFixture(dltFailures = Int.MAX_VALUE)
        val healthyTopic = "${fixture.topic}.healthy"
        fixture.createTopics(fixture.topic, healthyTopic)
        val unsettled = fixture.event(sequence = 0)
        val later = fixture.event(sequence = 1, topic = healthyTopic)
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { throw IllegalStateException("boom") }
        fixture.sut.registerReceiver<KeyedTestEvent, String>(healthyTopic) { fixture.handled += it }
        val successor = fixture.consumer()
        successor.registerReceiver<KeyedTestEvent, String>(fixture.topic) { fixture.handled += it }
        withContext(Dispatchers.IO) { fixture.producer.send(unsettled) }
        fixture.runUntil {
            if (fixture.dltProducer.attempts.get() == 1) fixture.producer.send(later)
            later in fixture.handled
        }

        whenn()
        fixture.runUntil(successor) { unsettled in fixture.handled }

        then()
        assertEquals(setOf(later, unsettled), fixture.handled.toSet())
    }

    @Test
    fun `should report an undecodable event in production without its content`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.createTopics(fixture.topic)
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { fixture.handled += it }
        val undecodable = PersonalTestEvent(Uuid.random(), name = "Maria Kovalenko", topic = fixture.topic)
        val next = fixture.event(sequence = 1)
        withContext(Dispatchers.IO) {
            fixture.producer.publish(fixture.topic, null, KafkaTestBroker.protoBuf.encodeToByteArray(undecodable))
            fixture.producer.send(next)
        }

        whenn()
        val lines = CapturedLog("KafkaEventConsumer").use { log ->
            fixture.runUntil { fixture.handled.isNotEmpty() }
            log.linesVisibleInProduction(containing = fixture.topic)
        }

        then()
        assertEquals(listOf(next), fixture.handled.toList())
        assertEquals(1, lines.size)
        assertTrue(lines.single().startsWith("Dropped an undecodable event, topic: ${fixture.topic}"))
        assertFalse("Kovalenko" in lines.single())
    }
}
