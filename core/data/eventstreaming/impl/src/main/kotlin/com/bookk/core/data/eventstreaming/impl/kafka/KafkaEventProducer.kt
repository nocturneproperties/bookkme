package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.trace.Trace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.awaitAll
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.Producer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.errors.TimeoutException
import org.apache.kafka.common.serialization.ByteArraySerializer
import org.apache.kafka.common.serialization.StringSerializer
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.seconds

class KafkaEventProducer internal constructor(
    private val producer: Producer<String, ByteArray>,
    private val protoBuf: ProtoBuf,
) : EventStreaming.Producer<String>, EventStreaming.RawProducer<String> {

    constructor(servers: List<String>, client: String, protoBuf: ProtoBuf) : this(
        KafkaProducer(settings(servers, client), StringSerializer(), ByteArraySerializer()),
        protoBuf,
    )

    override suspend fun <T : EventStreaming.Event<String>> send(data: T, kType: KType) {
        val encodedData = protoBuf.encodeToByteArray(protoBuf.serializersModule.serializer(kType), data)
        publishOrThrow(RawRecord(data.topic, data.partitionKey, encodedData, trace = Trace.current()))
    }

    override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
        publishOrThrow(RawRecord(topic, partitionKey, payload))
    }

    override suspend fun publishAll(records: List<RawRecord<String>>): List<Publication> {
        return sendAllSkippingTimedOutTopics(records).awaitAll()
    }

    private suspend fun publishOrThrow(record: RawRecord<String>) {
        val publication = publishAll(listOf(record)).single()
        if (publication is Publication.Rejected) throw publication.error
    }

    private fun sendAllSkippingTimedOutTopics(records: List<RawRecord<String>>): List<Deferred<Publication>> {
        val timedOutByTopic = mutableMapOf<String, Deferred<Publication>>()
        return records.map { record ->
            timedOutByTopic[record.topic] ?: sendAsync(record).also { publication ->
                if (publication.hasTimedOut()) timedOutByTopic[record.topic] = publication
            }
        }
    }

    private fun sendAsync(record: RawRecord<String>): Deferred<Publication> {
        val publication = CompletableDeferred<Publication>()
        producer.send(record.toProducerRecord()) { _, exception ->
            publication.complete(exception?.let(Publication::Rejected) ?: Publication.Settled)
        }
        return publication
    }

    private fun Deferred<Publication>.hasTimedOut(): Boolean {
        if (!isCompleted) return false
        val publication = getCompleted()
        return publication is Publication.Rejected && publication.error is TimeoutException
    }

    private fun RawRecord<String>.toProducerRecord(): ProducerRecord<String, ByteArray> {
        val producerRecord = ProducerRecord<String, ByteArray>(topic, partitionKey, payload)
        dataSubject?.let { producerRecord.headers().addDataSubject(it, protoBuf) }
        trace?.let { producerRecord.headers().addTrace(it) }
        return producerRecord
    }

    internal companion object {
        private val MAX_BLOCK = 5.seconds
        private val DELIVERY_TIMEOUT = 40.seconds

        fun settings(servers: List<String>, client: String): Map<String, Any> {
            return mapOf(
                ProducerConfig.CLIENT_ID_CONFIG to client,
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to servers.joinToString { it },
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG to "true",
                ProducerConfig.RETRIES_CONFIG to 10,
                ProducerConfig.ACKS_CONFIG to "all",
                ProducerConfig.MAX_BLOCK_MS_CONFIG to MAX_BLOCK.inWholeMilliseconds,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG to DELIVERY_TIMEOUT.inWholeMilliseconds.toInt(),
            )
        }
    }
}
