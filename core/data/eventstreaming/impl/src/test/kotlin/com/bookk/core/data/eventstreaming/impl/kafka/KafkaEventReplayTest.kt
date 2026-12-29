package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.impl.InMemoryExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.data.eventstreaming.impl.UndatedTestEvent
import com.bookk.core.data.eventstreaming.impl.inMemoryEventIdempotencyStorage
import com.bookk.core.data.eventstreaming.registerReceiver
import com.bookk.core.domain.datasource.transaction.mockedTransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class KafkaEventReplayTest {

    private class SutFixture {
        val transactionManager = mockedTransactionManager()
        val dltProducer = mockk<EventStreaming.Producer<String>>()
        val sut = KafkaEventConsumer(
            servers = listOf("localhost:9092"),
            consumerGroup = GROUP,
            eventIdempotencyStorage = inMemoryEventIdempotencyStorage(),
            protoBuf = KafkaTestBroker.protoBuf,
            dltProducer = dltProducer,
            exhaustedEventDataSource = InMemoryExhaustedEventDataSource(transactionManager),
            transactionManager = transactionManager,
        )
    }

    private val event = KeyedTestEvent(entityId = "entity-1", sequence = 0, topic = TOPIC)
    private val readable = ParkedPayload.Readable(KafkaTestBroker.protoBuf.encodeToByteArray(event))
    private val exhausted = ExhaustedEvent.stub(originalTopic = TOPIC, payload = readable)

    @Test
    fun `should send a replayed event to its consumer group's dlt topic with every attempt left`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = slot<DltEvent>()
        coEvery { fixture.dltProducer.send(capture(sent), any()) } just Runs
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { }

        whenn()
        val replayed = fixture.sut.replay(exhausted)

        then()
        assertTrue(replayed?.isFinished == true)
        assertEquals(DltRetry.dltTopic(TOPIC, GROUP), sent.captured.topic)
        assertEquals(TOPIC, sent.captured.originalTopic)
        assertEquals(0, sent.captured.attempt)
        assertEquals(event, KafkaTestBroker.protoBuf.decodeFromByteArray<KeyedTestEvent>(sent.captured.payload))
    }

    @Test
    fun `should date a replayed event stored without a time by when it was parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = slot<DltEvent>()
        coEvery { fixture.dltProducer.send(capture(sent), any()) } just Runs
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { }
        val undated = UndatedTestEvent(userId = Uuid.random(), name = "Alice", topic = TOPIC)
        val parked = ExhaustedEvent.stub(
            originalTopic = TOPIC,
            payload = ParkedPayload.Readable(KafkaTestBroker.protoBuf.encodeToByteArray(undated)),
            parkedAt = Instant.parse("2026-12-01T10:00:00Z"),
        )

        whenn()
        fixture.sut.replay(parked)

        then()
        val event = KafkaTestBroker.protoBuf.decodeFromByteArray<PersonalTestEvent>(sent.captured.payload)
        assertEquals(parked.parkedAt, event.occurredAt)
    }

    @Test
    fun `should count a replay as one more delayed attempt`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = slot<DltEvent>()
        coEvery { fixture.dltProducer.send(capture(sent), any()) } just Runs
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { }

        whenn()
        fixture.sut.replay(exhausted.copy(delayedAttempts = 1))

        then()
        assertEquals(2, sent.captured.delayedAttempts)
    }

    @Test
    fun `should not replay an event of a topic it has no receiver for`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<KeyedTestEvent, String>("kafka.replay.other") { }

        whenn()
        val replayed = fixture.sut.replay(exhausted)

        then()
        assertNull(replayed)
        coVerify(exactly = 0) { fixture.dltProducer.send(any<DltEvent>(), any()) }
    }

    @Test
    fun `should send the readable payload of a replayed personal event to the dlt topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = slot<DltEvent>()
        coEvery { fixture.dltProducer.send(capture(sent), any()) } just Runs
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { }
        val event = PersonalTestEvent(userId = Uuid.random(), name = "Alice", topic = TOPIC)
        val payload = ParkedPayload.Readable(KafkaTestBroker.protoBuf.encodeToByteArray(event))

        whenn()
        val replayed = fixture.sut.replay(ExhaustedEvent.stub(originalTopic = TOPIC, payload = payload))

        then()
        assertTrue(replayed?.isFinished == true)
        assertEquals(event, KafkaTestBroker.protoBuf.decodeFromByteArray<PersonalTestEvent>(sent.captured.payload))
        assertEquals(DataSubjectIds.of(event.dataSubject), sent.captured.dataSubject)
    }

    @Test
    fun `should drop a replayed event whose data subject was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { }
        val erased = ExhaustedEvent.stub(originalTopic = TOPIC, payload = ParkedPayload.SubjectErased)

        whenn()
        val replayed = fixture.sut.replay(erased)

        then()
        assertTrue(replayed?.isFinished == true)
        coVerify(exactly = 0) { fixture.dltProducer.send(any<DltEvent>(), any()) }
    }

    @Test
    fun `should not replay an event whose parked payload cannot be opened`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<PersonalTestEvent, String>(TOPIC) { }
        val unreadable = ExhaustedEvent.stub(originalTopic = TOPIC, payload = ParkedPayload.Unreadable("tampered"))

        whenn()
        val replayed = fixture.sut.replay(unreadable)

        then()
        assertNull(replayed)
        coVerify(exactly = 0) { fixture.dltProducer.send(any<DltEvent>(), any()) }
    }

    @Test
    fun `should not replay an event its receiver can no longer decode`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.sut.registerReceiver<KeyedTestEvent, String>(TOPIC) { }
        val undecodable = ParkedPayload.Readable(byteArrayOf(1, 2, 3))
        coEvery { fixture.dltProducer.send(any<DltEvent>(), any()) } just Runs

        whenn()
        val replayed = fixture.sut.replay(ExhaustedEvent.stub(originalTopic = TOPIC, payload = undecodable))

        then()
        assertNull(replayed)
        coVerify(exactly = 0) { fixture.dltProducer.send(any<DltEvent>(), any()) }
    }

    private companion object {
        const val TOPIC = "kafka.replay"
        const val GROUP = "appointments_group"
    }
}
