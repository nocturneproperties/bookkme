package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.CapturedLog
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
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class KafkaUndecodableEventTest {

    companion object {
        private val UNDECODABLE = byteArrayOf(1, 2, 3)

        @JvmStatic
        @BeforeAll
        fun startBroker() {
            KafkaTestBroker.servers
        }
    }

    private class SutFixture(failedSaves: Int = 0) {
        val topic = "undecodable.${Uuid.random()}"
        val dltTopic = DltRetry.dltTopic(topic, "$topic-group")
        val producer = KafkaEventProducer(KafkaTestBroker.servers, "undecodable-test", KafkaTestBroker.protoBuf)
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = FlakyExhaustedEventDataSource(failedSaves, transactionManager)
        val handled = ConcurrentLinkedQueue<Event<String>>()
        val sut = KafkaEventConsumer(
            servers = KafkaTestBroker.servers,
            consumerGroup = "$topic-group",
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            protoBuf = KafkaTestBroker.protoBuf,
            dltProducer = producer,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
        )

        init {
            listOf(topic, dltTopic).forEach { KafkaTestBroker.createTopic(it, partitions = 1) }
        }

        fun parked(): List<DltEvent> {
            return exhaustedEventDataSource.findByOriginalTopic(topic)
        }

        suspend fun publishUndecodable(dataSubject: DataSubject? = null) {
            producer.publishAll(listOf(RawRecord(topic, null, UNDECODABLE, dataSubject)))
        }

        suspend fun runUntil(condition: () -> Boolean) {
            withContext(Dispatchers.IO) {
                val job = sut.start(CoroutineScope(SupervisorJob() + Dispatchers.IO))
                withTimeoutOrNull(15.seconds) { while (!condition()) delay(50.milliseconds) }
                job.cancelAndJoin()
            }
        }
    }

    @Test
    fun `should park an undecodable event as it arrived and handle the next one`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { fixture.handled += it }
        val next = KeyedTestEvent(entityId = "entity-1", sequence = 1, topic = fixture.topic)
        fixture.publishUndecodable()
        fixture.producer.send(next)

        whenn()
        fixture.runUntil { fixture.handled.isNotEmpty() }

        then()
        val parked = fixture.parked().single()
        assertArrayEquals(UNDECODABLE, parked.payload)
        assertTrue(parked.idempotencyKey.startsWith("${fixture.topic}-0-0-"))
        assertEquals(listOf<Event<String>>(next), fixture.handled.toList())
    }

    @Test
    fun `should park an undecodable event later when it could not be stored at first`() = runIntegrationTest {
        given()
        val fixture = SutFixture(failedSaves = 1)
        fixture.sut.registerReceiver<KeyedTestEvent, String>(fixture.topic) { fixture.handled += it }
        fixture.publishUndecodable()

        whenn()
        fixture.runUntil { fixture.parked().isNotEmpty() }

        then()
        assertArrayEquals(UNDECODABLE, fixture.parked().single().payload)
    }

    @Test
    fun `should park an undecodable personal event with the data subject its record names`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(fixture.topic) { fixture.handled += it }
        val subject = DataSubject.Client(clientId = Uuid.random(), userId = Uuid.random())
        fixture.publishUndecodable(subject)

        whenn()
        fixture.runUntil { fixture.parked().isNotEmpty() }

        then()
        assertEquals(DataSubjectIds.of(subject), fixture.parked().single().dataSubject)
    }

    @Test
    fun `should drop an undecodable personal event whose data subject was erased`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(fixture.topic) { fixture.handled += it }
        val subject = DataSubject.User(Uuid.random())
        val next = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = fixture.topic)
        fixture.exhaustedEventDataSource.erase(subject)
        fixture.publishUndecodable(subject)
        fixture.producer.send(next)

        whenn()
        fixture.runUntil { fixture.handled.isNotEmpty() }

        then()
        assertTrue(fixture.parked().isEmpty())
    }

    @Test
    fun `should drop an undecodable personal event that names no data subject and report it`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(fixture.topic) { fixture.handled += it }
        val next = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = fixture.topic)
        fixture.publishUndecodable()
        fixture.producer.send(next)

        whenn()
        val lines = CapturedLog("KafkaEventConsumer").use { log ->
            fixture.runUntil { fixture.handled.isNotEmpty() }
            log.linesVisibleInProduction(containing = fixture.topic)
        }

        then()
        assertTrue(fixture.parked().isEmpty())
        assertEquals(
            1,
            lines.count {
                it.startsWith("Dropped an undecodable event, topic: ${fixture.topic}")
            },
        ) { "$lines" }
    }

    @Test
    fun `should park a retried personal event that no longer decodes`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(fixture.topic) { fixture.handled += it }
        val subject = DataSubjectIds.of(DataSubject.User(Uuid.random()))
        val attempts = listOf(1, DltRetry.DEFAULT_MAX_ATTEMPTS)
        attempts.forEach { attempt ->
            fixture.producer.send(
                DltEvent(
                    payload = UNDECODABLE,
                    originalTopic = fixture.topic,
                    attempt = attempt,
                    topic = fixture.dltTopic,
                    dataSubject = subject,
                ),
            )
        }

        whenn()
        fixture.runUntil { fixture.parked().size == attempts.size }

        then()
        assertEquals(attempts, fixture.parked().map { it.attempt })
        assertEquals(setOf(subject), fixture.parked().map { it.dataSubject }.toSet())
    }
}
