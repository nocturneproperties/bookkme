package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Parked
import com.bookk.core.data.eventstreaming.impl.IdempotentDelivery
import com.bookk.core.data.eventstreaming.impl.logDelivered
import com.bookk.core.data.eventstreaming.impl.logFailed
import com.bookk.core.data.eventstreaming.impl.logUndecodable
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import io.ktor.util.logging.Logger
import kotlinx.coroutines.delay
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import org.apache.kafka.clients.consumer.ConsumerRecord
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.milliseconds

internal class KafkaEventReceiver<T : Event<String>>(
    val topic: String,
    val dltTopic: String,
    private val type: KType,
    private val onEvent: suspend (T) -> Unit,
    private val protoBuf: ProtoBuf,
    private val idempotentDelivery: IdempotentDelivery,
    private val dltProducer: EventStreaming.Producer<String>,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    private val maxAttempts: Int,
    private val logger: Logger,
) {

    suspend fun receive(record: ConsumerRecord<String, ByteArray>) {
        if (record.topic() == dltTopic) {
            retry(record.value())
        } else {
            deliver(record.value(), FIRST_ATTEMPT)
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(payload: ByteArray): T {
        return protoBuf.decodeFromByteArray(protoBuf.serializersModule.serializer(type), payload) as T
    }

    private suspend fun retry(encodedDltEvent: ByteArray) {
        val dltEvent = decodeDltEventOrNull(encodedDltEvent) ?: return

        delay(DltRetry.backoffMillis(dltEvent.attempt).milliseconds)
        if (dltEvent.isExhausted()) parkOrRequeue(dltEvent) else deliver(dltEvent.payload, dltEvent.attempt)
    }

    private fun decodeDltEventOrNull(encodedDltEvent: ByteArray): DltEvent? {
        return runCatching { protoBuf.decodeFromByteArray(DltEvent.serializer(), encodedDltEvent) }
            .onFailure { logger.error("Failed to decode dlt event: {}", it.message) }
            .getOrNull()
    }

    private suspend fun deliver(payload: ByteArray, attempt: Int) {
        val event = decodeOrNull(payload) ?: return

        logger.debug("Received event, Topic: {}. Event: {}", event.topic, event)
        idempotentDelivery.deliver(event, onEvent)
            .onSuccess { outcome -> logger.logDelivered(event, outcome) }
            .onFailure { error ->
                logger.logFailed(event, error)
                retryLaterOrPark(payload, failedAttempts = attempt + 1)
            }
    }

    private fun decodeOrNull(payload: ByteArray): T? {
        return runCatching { decode(payload) }
            .onFailure { error -> logger.logUndecodable(topic, error) }
            .getOrNull()
    }

    private suspend fun retryLaterOrPark(payload: ByteArray, failedAttempts: Int) {
        val dltEvent = DltEvent(payload = payload, originalTopic = topic, attempt = failedAttempts, topic = dltTopic)
        if (dltEvent.isExhausted()) parkOrRequeue(dltEvent) else dltProducer.send(dltEvent)
    }

    private fun DltEvent.isExhausted(): Boolean {
        return DltRetry.isExhausted(attempt, maxAttempts)
    }

    private suspend fun parkOrRequeue(dltEvent: DltEvent) {
        transactionManager.transaction { park(dltEvent) }
            .onFailure {
                logger.error(
                    "Failed to persist exhausted event for topic: {}. Retrying. Error: {}",
                    topic,
                    it.message,
                )
                dltProducer.send(dltEvent.copy(attempt = dltEvent.attempt + 1))
            }
    }

    private suspend fun park(dltEvent: DltEvent) {
        if (exhaustedEventDataSource.save(decode(dltEvent.payload), dltEvent) == Parked.SubjectErased) {
            logger.info("Dropped a failing event of an erased data subject, topic: {}", topic)
        }
    }

    private companion object {
        const val FIRST_ATTEMPT = 0
    }
}
