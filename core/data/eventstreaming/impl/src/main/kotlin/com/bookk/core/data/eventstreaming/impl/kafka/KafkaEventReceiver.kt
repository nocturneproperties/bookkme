package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Parked
import com.bookk.core.data.eventstreaming.dataSubjectOrNull
import com.bookk.core.data.eventstreaming.impl.IdempotentDelivery
import com.bookk.core.data.eventstreaming.impl.datedPayload
import com.bookk.core.data.eventstreaming.impl.isPersonalEvent
import com.bookk.core.data.eventstreaming.impl.logDelivered
import com.bookk.core.data.eventstreaming.impl.logFailed
import com.bookk.core.data.eventstreaming.impl.logParkingUndecodable
import com.bookk.core.data.eventstreaming.impl.logUndecodable
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.log.causeTypes
import io.ktor.util.logging.Logger
import kotlinx.coroutines.delay
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import org.apache.kafka.clients.consumer.ConsumerRecord
import kotlin.reflect.KType
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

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

    private val isPersonal = type.isPersonalEvent()

    suspend fun receive(record: ConsumerRecord<String, ByteArray>) {
        if (record.topic() == dltTopic) {
            retry(record)
        } else {
            deliver(firstDeliveryOf(record))
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(payload: ByteArray): T {
        return protoBuf.decodeFromByteArray(protoBuf.serializersModule.serializer(type), payload) as T
    }

    fun datedPayload(payload: ByteArray, parkedAt: Instant): ByteArray {
        return protoBuf.datedPayload(protoBuf.serializersModule.serializer(type).descriptor, payload, parkedAt)
    }

    private suspend fun retry(record: ConsumerRecord<String, ByteArray>) {
        val dltEvent = decodeDltEventOrNull(record) ?: return

        delay(remainingBackoff(dltEvent, record))
        if (dltEvent.isExhausted()) {
            parkOrRequeue(dltEvent)
        } else {
            deliver(dltEvent)
        }
    }

    private fun remainingBackoff(dltEvent: DltEvent, record: ConsumerRecord<String, ByteArray>): Duration {
        val backoff = DltRetry.backoffMillis(dltEvent.attempt).milliseconds
        val sentAt = Instant.fromEpochMilliseconds(record.timestamp())
        val waited = Clock.System.now() - sentAt
        return (backoff - waited).coerceIn(Duration.ZERO, backoff)
    }

    private fun decodeDltEventOrNull(record: ConsumerRecord<String, ByteArray>): DltEvent? {
        return runCatching { protoBuf.decodeFromByteArray(DltEvent.serializer(), record.value()) }
            .onFailure { logger.logUnreadableDltRecord(record, it) }
            .getOrNull()
    }

    private fun Logger.logUnreadableDltRecord(record: ConsumerRecord<String, ByteArray>, error: Throwable) {
        error(
            "Dropped an unreadable dlt record, topic: {}, partition: {}, offset: {}. Error: {}",
            record.topic(),
            record.partition(),
            record.offset(),
            error.causeTypes(),
        )
    }

    private fun firstDeliveryOf(record: ConsumerRecord<String, ByteArray>): DltEvent {
        return DltEvent(
            payload = record.value(),
            originalTopic = topic,
            attempt = FIRST_ATTEMPT,
            topic = dltTopic,
            idempotencyKey = "$topic-${record.partition()}-${record.offset()}-${record.timestamp()}",
            dataSubject = record.headers().dataSubjectIds(protoBuf),
        )
    }

    private suspend fun deliver(delivery: DltEvent) {
        val event = runCatching { decode(delivery.payload) }
            .getOrElse { return parkOrRequeue(delivery) }

        logger.debug("Received event, Topic: {}. Event: {}", event.topic, event)
        idempotentDelivery.deliver(event, onEvent)
            .onSuccess { outcome -> logger.logDelivered(event, outcome) }
            .onFailure { error ->
                logger.logFailed(event, idempotentDelivery.consumerGroup, error)
                retryLaterOrPark(event, delivery)
            }
    }

    private suspend fun retryLaterOrPark(event: T, delivery: DltEvent) {
        val dltEvent = DltEvent(
            payload = delivery.payload,
            originalTopic = topic,
            attempt = delivery.attempt + 1,
            topic = dltTopic,
            dataSubject = event.dataSubjectOrNull()?.let(DataSubjectIds::of),
            delayedAttempts = delivery.delayedAttempts,
        )
        if (dltEvent.isExhausted()) {
            parkOrRequeue(dltEvent)
        } else {
            dltProducer.send(dltEvent)
        }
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
                    it.causeTypes(),
                )
                dltProducer.send(dltEvent.copy(attempt = dltEvent.attempt + 1))
            }
    }

    private suspend fun park(dltEvent: DltEvent) {
        val event = runCatching { decode(dltEvent.payload) }.getOrElse { return parkUndecodable(dltEvent, it) }
        logIfSubjectErased(exhaustedEventDataSource.save(event, dltEvent))
    }

    private suspend fun parkUndecodable(dltEvent: DltEvent, error: Throwable) {
        if (isPersonal && dltEvent.dataSubject == null) return logger.logUndecodable(topic, error)

        logger.logParkingUndecodable(topic, error)
        logIfSubjectErased(exhaustedEventDataSource.saveUndecodable(dltEvent))
    }

    private fun logIfSubjectErased(parked: Parked) {
        if (parked == Parked.SubjectErased) {
            logger.info("Dropped a failing event of an erased data subject, topic: {}", topic)
        }
    }

    private companion object {
        const val FIRST_ATTEMPT = 0
    }
}
