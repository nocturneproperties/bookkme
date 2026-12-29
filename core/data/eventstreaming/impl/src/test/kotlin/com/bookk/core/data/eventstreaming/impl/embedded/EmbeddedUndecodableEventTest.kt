package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.impl.CapturedLog
import com.bookk.core.data.eventstreaming.impl.FlakyExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.hours
import kotlin.uuid.Uuid

internal class EmbeddedUndecodableEventTest {

    private class SutFixture(failedSaves: Int = 0) {
        val transactionManager = mockedTransactionManager()
        val exhaustedEventDataSource = FlakyExhaustedEventDataSource(failedSaves, transactionManager)
        val topicQueueHolder = TopicQueueHolder<String>()
        val producer = EmbeddedEventProducer(topicQueueHolder)
        val handled = ConcurrentLinkedQueue<Event<String>>()
        val sut = EmbeddedEventConsumer(
            topicQueueHolder = topicQueueHolder,
            protoBuf = encodedEventProtoBuf,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            consumerGroup = "business_group",
        )

        fun parked(): List<DltEvent> {
            return exhaustedEventDataSource.findByOriginalTopic(TOPIC)
        }

        suspend fun publishUndecodable(dataSubject: DataSubject? = null) {
            producer.publishAll(listOf(RawRecord(TOPIC, null, UNDECODABLE, dataSubject))).single().awaitSettled()
        }
    }

    private fun TestScope.advanceThroughRetries() {
        runCurrent()
        advanceTimeBy(1.hours)
        runCurrent()
    }

    @Test
    fun `should park an undecodable event as it arrived and handle the next one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)
        val next = KeyedTestEvent(entityId = "entity-1", sequence = 1, topic = TOPIC)

        whenn()
        fixture.publishUndecodable()
        fixture.producer.publishEncoded(next)
        advanceThroughRetries()

        then()
        assertArrayEquals(UNDECODABLE, fixture.parked().single().payload)
        assertEquals(listOf<Event<String>>(next), fixture.handled.toList())
    }

    @Test
    fun `should park an undecodable event later when it could not be stored at first`() = runUnitTest {
        given()
        val fixture = SutFixture(failedSaves = 1)
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)

        whenn()
        fixture.publishUndecodable()
        advanceThroughRetries()

        then()
        assertArrayEquals(UNDECODABLE, fixture.parked().single().payload)
        assertTrue(fixture.handled.isEmpty())
    }

    @Test
    fun `should park an undecodable event once when it is relayed twice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)

        whenn()
        repeat(2) { fixture.publishUndecodable() }
        advanceThroughRetries()

        then()
        assertEquals(1, fixture.parked().size)
    }

    @Test
    fun `should park an undecodable personal event with the data subject its record names`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)
        val subject = DataSubject.Client(clientId = Uuid.random(), userId = Uuid.random())

        whenn()
        fixture.publishUndecodable(subject)
        advanceThroughRetries()

        then()
        assertEquals(DataSubjectIds.of(subject), fixture.parked().single().dataSubject)
    }

    @Test
    fun `should drop an undecodable personal event whose data subject was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)
        val subject = DataSubject.User(Uuid.random())
        fixture.exhaustedEventDataSource.erase(subject)

        whenn()
        val lines = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.publishUndecodable(subject)
            advanceThroughRetries()
            log.linesVisibleInProduction(containing = TOPIC)
        }

        then()
        assertTrue(fixture.parked().isEmpty())
        assertEquals("Dropped a failing event of an erased data subject, topic: $TOPIC", lines.last())
    }

    @Test
    fun `should drop an undecodable personal event that names no data subject and report it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { fixture.handled += it }
        fixture.sut.start(backgroundScope)

        whenn()
        val lines = CapturedLog("EmbeddedEventConsumer").use { log ->
            fixture.publishUndecodable()
            advanceThroughRetries()
            log.linesVisibleInProduction(containing = TOPIC)
        }

        then()
        assertTrue(fixture.parked().isEmpty())
        assertTrue(lines.single().startsWith("Dropped an undecodable event, topic: $TOPIC"))
    }

    private companion object {
        const val TOPIC = "embedded.undecodable"
        val UNDECODABLE = byteArrayOf(1, 2, 3)
    }
}
