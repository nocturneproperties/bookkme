package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.DltRetry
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
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.logging.Logger
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import kotlin.reflect.KType
import kotlin.time.Instant

internal class EmbeddedEventReceiver<T : Event<String>>(
    val topic: String,
    val dltTopic: String,
    private val type: KType,
    private val onEvent: suspend (T) -> Unit,
    private val protoBuf: ProtoBuf,
    private val idempotentDelivery: IdempotentDelivery,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    private val maxAttempts: Int,
    private val logger: Logger,
) {

    private val isPersonal = type.isPersonalEvent()

    @Suppress("UNCHECKED_CAST")
    suspend fun receive(event: Event<String>): ReceiveResult {
        logger.debug("Event received: topic:{}, event:{}", event.topic, event)
        return when (event) {
            is EmbeddedDltEvent -> retry(event)
            is EmbeddedEncodedEvent -> deliverEncoded(event)
            else -> deliver(firstDeliveryOf(event as T))
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(payload: ByteArray): T {
        return protoBuf.decodeFromByteArray(protoBuf.serializersModule.serializer(type), payload) as T
    }

    fun datedPayload(payload: ByteArray, parkedAt: Instant): ByteArray {
        return protoBuf.datedPayload(protoBuf.serializersModule.serializer(type).descriptor, payload, parkedAt)
    }

    private suspend fun retry(dltEvent: EmbeddedDltEvent): ReceiveResult {
        return if (dltEvent.isExhausted() || dltEvent.originalEvent is EmbeddedEncodedEvent) {
            parkOrRetry(dltEvent)
        } else {
            deliver(dltEvent)
        }
    }

    private suspend fun deliverEncoded(encoded: EmbeddedEncodedEvent): ReceiveResult {
        val event = runCatching { decode(encoded.payload) }
            .getOrElse { return parkUndecodable(encoded, it) }

        return deliver(firstDeliveryOf(event))
    }

    private suspend fun parkUndecodable(encoded: EmbeddedEncodedEvent, error: Throwable): ReceiveResult {
        if (isPersonal && encoded.dataSubject == null) {
            logger.logUndecodable(topic, error)
            return ReceiveResult.Settled
        }

        logger.logParkingUndecodable(topic, error)
        return parkOrRetry(
            EmbeddedDltEvent(
                originalEvent = encoded,
                attempt = FIRST_ATTEMPT,
                delayedAttempts = 0,
                topic = dltTopic,
                trace = Trace.current(),
                idempotencyKey = encoded.idempotencyKey,
            ),
        )
    }

    private suspend fun firstDeliveryOf(event: T): EmbeddedDltEvent {
        return EmbeddedDltEvent(
            originalEvent = event,
            attempt = FIRST_ATTEMPT,
            delayedAttempts = 0,
            topic = dltTopic,
            trace = Trace.current(),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun deliver(delivery: EmbeddedDltEvent): ReceiveResult {
        val event = delivery.originalEvent as T
        val failure = idempotentDelivery.deliver(event, onEvent)
            .onSuccess { outcome -> logger.logDelivered(event, outcome) }
            .exceptionOrNull() ?: return ReceiveResult.Settled

        logger.logFailed(event, idempotentDelivery.consumerGroup, failure)
        return retryLaterOrPark(delivery)
    }

    private suspend fun retryLaterOrPark(delivery: EmbeddedDltEvent): ReceiveResult {
        val dltEvent = EmbeddedDltEvent(
            originalEvent = delivery.originalEvent,
            attempt = delivery.attempt + 1,
            delayedAttempts = delivery.delayedAttempts,
            topic = dltTopic,
            trace = delivery.trace,
        )
        return if (dltEvent.isExhausted()) {
            parkOrRetry(dltEvent)
        } else {
            ReceiveResult.RetryLater(dltEvent)
        }
    }

    private fun EmbeddedDltEvent.isExhausted(): Boolean {
        return DltRetry.isExhausted(attempt, maxAttempts)
    }

    private suspend fun parkOrRetry(dltEvent: EmbeddedDltEvent): ReceiveResult {
        val failure = transactionManager.transaction { park(dltEvent) }
            .exceptionOrNull() ?: return ReceiveResult.Settled
        if (dltEvent.attempt >= maxAttempts + PARKING_RETRIES) throw failure

        logger.error(
            "Failed to persist exhausted event for topic: {}. Retrying. Error: {}",
            topic,
            failure.causeTypes(),
        )
        return ReceiveResult.RetryLater(dltEvent.copy(attempt = dltEvent.attempt + 1))
    }

    private suspend fun park(dltEvent: EmbeddedDltEvent) {
        val event = dltEvent.originalEvent
        val parked = if (event is EmbeddedEncodedEvent) {
            exhaustedEventDataSource.saveUndecodable(dltEvent.toRecord(event.payload, event.dataSubject))
        } else {
            exhaustedEventDataSource.save(event, dltEvent.toRecord(encode(event), event.dataSubjectOrNull()))
        }
        if (parked == Parked.SubjectErased) {
            logger.info("Dropped a failing event of an erased data subject, topic: {}", topic)
        }
    }

    private fun EmbeddedDltEvent.toRecord(payload: ByteArray, dataSubject: DataSubject?): DltEvent {
        return DltEvent(
            payload = payload,
            originalTopic = this@EmbeddedEventReceiver.topic,
            attempt = attempt,
            topic = this@EmbeddedEventReceiver.topic,
            idempotencyKey = idempotencyKey,
            dataSubject = dataSubject?.let(DataSubjectIds::of),
            delayedAttempts = delayedAttempts,
        )
    }

    private fun encode(event: Event<String>): ByteArray {
        return protoBuf.encodeToByteArray(protoBuf.serializersModule.serializer(type), event)
    }

    private companion object {
        const val FIRST_ATTEMPT = 0
        const val PARKING_RETRIES = 3
    }
}
