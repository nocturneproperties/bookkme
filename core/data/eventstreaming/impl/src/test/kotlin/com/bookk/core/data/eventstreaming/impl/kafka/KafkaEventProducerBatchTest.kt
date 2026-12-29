package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.TakenMark
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import org.apache.kafka.clients.producer.Callback
import org.apache.kafka.clients.producer.MockProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.clients.producer.RecordMetadata
import org.apache.kafka.common.errors.RecordTooLargeException
import org.apache.kafka.common.errors.TimeoutException
import org.apache.kafka.common.header.internals.RecordHeaders
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal class KafkaEventProducerBatchTest {

    private class SutFixture {
        val mockProducer = MockProducer(false, null, StringSerializer(), ByteArraySerializer())
        val sut = KafkaEventProducer(mockProducer, KafkaTestBroker.protoBuf)
        val records = (0 until 3).map { RawRecord("topic.batch", "entity-1", byteArrayOf(it.toByte())) }
    }

    private class MissingTopicProducer(
        private val missingTopic: String,
    ) : MockProducer<String, ByteArray>(true, null, StringSerializer(), ByteArraySerializer()) {
        var waits = 0

        override fun send(record: ProducerRecord<String, ByteArray>, callback: Callback): Future<RecordMetadata> {
            if (record.topic() != missingTopic) return super.send(record, callback)
            waits++
            return callback.refuse(TimeoutException("Topic $missingTopic not present in metadata"))
        }
    }

    private class OversizeRefusingProducer :
        MockProducer<String, ByteArray>(true, null, StringSerializer(), ByteArraySerializer()) {

        override fun send(record: ProducerRecord<String, ByteArray>, callback: Callback): Future<RecordMetadata> {
            if (record.value().size <= LIMIT) return super.send(record, callback)
            return callback.refuse(RecordTooLargeException("too large"))
        }

        companion object {
            const val LIMIT = 10
        }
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
    fun `should reject only the record the broker refuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refusal = RecordTooLargeException("too large")
        val publishing = async { fixture.sut.publishAll(fixture.records) }
        runCurrent()

        whenn()
        fixture.mockProducer.completeNext()
        fixture.mockProducer.errorNext(refusal)
        fixture.mockProducer.completeNext()
        val (first, second, third) = publishing.await()

        then()
        assertEquals(listOf(Publication.Settled, Publication.Settled), listOf(first, third))
        assertSame(refusal, (second as Publication.Rejected).error)
    }

    @Test
    fun `should give up on an unanswered record well before its outbox mark expires`() = runUnitTest {
        given()
        val settings = KafkaEventProducer.settings(listOf("localhost:1"), "timeout-test")

        whenn()
        val deliveryTimeout = ProducerConfig(settings + serializers()).getInt(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG)

        then()
        assertEquals(40.seconds, deliveryTimeout.milliseconds)
        assertTrue(deliveryTimeout.milliseconds < TakenMark.DURATION / 2)
    }

    @Test
    fun `should throw what the broker answered when a single event is refused`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sending = async { runCatching { fixture.sut.send(UnkeyedTestEvent("payload", "topic.single")) } }
        val publishing = async { runCatching { fixture.sut.publish("topic.single", null, byteArrayOf(1)) } }
        runCurrent()

        whenn()
        repeat(2) { fixture.mockProducer.errorNext(RecordTooLargeException("too large")) }

        then()
        assertTrue(sending.await().exceptionOrNull() is RecordTooLargeException)
        assertTrue(publishing.await().exceptionOrNull() is RecordTooLargeException)
    }

    @Test
    fun `should wait for a topic that does not answer only once per batch`() = runUnitTest {
        given()
        val producer = MissingTopicProducer("topic.missing")
        val sut = KafkaEventProducer(producer, KafkaTestBroker.protoBuf)
        val topics = listOf("topic.missing", "topic.fine", "topic.missing", "topic.missing", "topic.fine")

        whenn()
        val published = sut.publishAll(topics.map { RawRecord(it, null, byteArrayOf(1)) })

        then()
        assertEquals(1, producer.waits)
        assertEquals(topics.map { it == "topic.missing" }, published.map { it is Publication.Rejected })
        assertEquals(listOf("topic.fine", "topic.fine"), producer.history().map { it.topic() })
    }

    @Test
    fun `should still send the other events of a topic after one is refused at once`() = runUnitTest {
        given()
        val producer = OversizeRefusingProducer()
        val sut = KafkaEventProducer(producer, KafkaTestBroker.protoBuf)
        val payloads = listOf(ByteArray(OversizeRefusingProducer.LIMIT + 1), byteArrayOf(1))

        whenn()
        val published = sut.publishAll(payloads.map { RawRecord("topic.batch", null, it) })

        then()
        assertEquals(listOf(true, false), published.map { it is Publication.Rejected })
        assertEquals(1, producer.history().size)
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

private fun serializers(): Map<String, Any> {
    return mapOf(
        ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
        ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG to ByteArraySerializer::class.java,
    )
}

private fun Callback.refuse(error: Exception): Future<RecordMetadata> {
    onCompletion(null, error)
    return CompletableFuture.failedFuture(error)
}
