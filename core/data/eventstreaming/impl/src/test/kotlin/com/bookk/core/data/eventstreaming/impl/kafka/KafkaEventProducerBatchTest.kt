package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import org.apache.kafka.clients.producer.MockProducer
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class KafkaEventProducerBatchTest {

    private class SutFixture {
        val mockProducer = MockProducer(false, null, StringSerializer(), ByteArraySerializer())
        val sut = KafkaEventProducer(mockProducer, KafkaTestBroker.protoBuf)
        val records = (0 until 3).map { RawRecord("topic.batch", "entity-1", byteArrayOf(it.toByte())) }
    }

    @Test
    fun `should send every record of a batch before waiting for the first acknowledgement`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val publishing = async { fixture.sut.publishAll(fixture.records) }
        runCurrent()

        then()
        assertEquals(listOf<Byte>(0, 1, 2), fixture.mockProducer.history().map { it.value().single() })
        assertFalse(publishing.isCompleted)
        repeat(3) { fixture.mockProducer.completeNext() }
        publishing.await()
    }

    @Test
    fun `should fail the batch when a record is rejected by the broker`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val publishing = async { runCatching { fixture.sut.publishAll(fixture.records) } }
        runCurrent()

        whenn()
        fixture.mockProducer.completeNext()
        fixture.mockProducer.errorNext(RuntimeException("broker rejected"))
        fixture.mockProducer.completeNext()

        then()
        assertTrue(publishing.await().exceptionOrNull() is RuntimeException)
    }

    @Test
    fun `should name the data subject of a record in its header only when it has one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subject = DataSubject.Client(clientId = Uuid.random(), userId = Uuid.random())
        val personal = RawRecord("topic.personal", "entity-1", byteArrayOf(1), subject)
        val publishing = async { fixture.sut.publishAll(listOf(personal, fixture.records.first())) }

        whenn()
        runCurrent()

        then()
        val headers = fixture.mockProducer.history().map { it.headers() }
        assertEquals(DataSubjectIds.of(subject), headers.first().dataSubjectIds(KafkaTestBroker.protoBuf))
        assertEquals(0, headers.last().count())
        repeat(2) { fixture.mockProducer.completeNext() }
        publishing.await()
    }

    @Test
    fun `should carry the trace of a record in its header only when it has one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val trace = Trace.start("request:1").next("event:1")
        val traced = RawRecord("topic.traced", "entity-1", byteArrayOf(1), trace = trace)
        val publishing = async { fixture.sut.publishAll(listOf(traced, fixture.records.first())) }

        whenn()
        runCurrent()

        then()
        assertEquals(listOf(trace, null), fixture.mockProducer.history().map { it.headers().trace() })
        repeat(2) { fixture.mockProducer.completeNext() }
        publishing.await()
    }

    @Test
    fun `should read no trace from a header it does not understand`() = runUnitTest {
        given()
        val headers = RecordHeaders().add(TRACE_HEADER, "anna@example.com".encodeToByteArray())

        whenn()
        val trace = headers.trace()

        then()
        assertNull(trace)
    }

    @Test
    fun `should read no data subject from a header it does not understand`() = runUnitTest {
        given()
        val headers = RecordHeaders().add(DATA_SUBJECT_HEADER, byteArrayOf(0x7f, 0x7f, 0x7f))

        whenn()
        val ids = headers.dataSubjectIds(KafkaTestBroker.protoBuf)

        then()
        assertNull(ids)
    }
}
