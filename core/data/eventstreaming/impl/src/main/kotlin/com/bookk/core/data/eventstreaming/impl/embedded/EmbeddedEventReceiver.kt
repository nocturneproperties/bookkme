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
import com.bookk.core.data.eventstreaming.impl.isPersonalEvent
import com.bookk.core.data.eventstreaming.impl.logDelivered
import com.bookk.core.data.eventstreaming.impl.logFailed
import com.bookk.core.data.eventstreaming.impl.logParkingUndecodable
import com.bookk.core.data.eventstreaming.impl.logUndecodable
import com.bookk.core.domain.datasource.transaction.TransactionManager
import io.ktor.util.logging.Logger
import kotlinx.coroutines.delay
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.serializer
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.milliseconds

internal class EmbeddedEventReceiver<T : Event<String>>(
    val topic: String,
    val dltTopic: String,
    private val type: KType,
    private val onEvent: suspend (T) -> Unit,
    private val protoBuf: ProtoBuf,
    private val idempotentDelivery: IdempotentDelivery,
    private val topicQueueHolder: TopicQueueHolder<String>,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    private val maxAttempts: Int,
    private val logger: Logger,
) {

    private val isPersonal = type.isPersonalEvent()

    @Suppress("UNCHECKED_CAST")
    suspend fun receive(event: Event<String>) {
        logger.debug("Event received: topic:{}, event:{}", event.topic, event)
        when (event) {
            is EmbeddedDltEvent -> retry(event)
            is EmbeddedEncodedEvent -> deliverEncoded(event)
            else -> deliver(event as T, FIRST_ATTEMPT)
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(payload: ByteArray): T {
        return protoBuf.decodeFromByteArray(protoBuf.serializersModule.serializer(type), payload) as T
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun retry(dltEvent: EmbeddedDltEvent) {
        delay(DltRetry.backoffMillis(dltEvent.attempt).milliseconds)
        if (dltEvent.isExhausted() || dltEvent.originalEvent is EmbeddedEncodedEvent) {
            parkOrRequeue(dltEvent)
        } else {
            deliver(dltEvent.originalEvent as T, dltEvent.attempt)
        }
    }

    private suspend fun deliverEncoded(encoded: EmbeddedEncodedEvent) {
        val event = runCatching { decode(encoded.payload) }
            .getOrElse { return parkUndecodable(encoded, it) }

        deliver(event, FIRST_ATTEMPT)
    }

    private suspend fun parkUndecodable(encoded: EmbeddedEncodedEvent, error: Throwable) {
        if (isPersonal && encoded.dataSubject == null) {
            return logger.logUndecodable(topic, error)
        }

        logger.logParkingUndecodable(topic, error)
        parkOrRequeue(
            EmbeddedDltEvent(
                originalEvent = encoded,
                attempt = FIRST_ATTEMPT,
                topic = dltTopic,
                idempotencyKey = encoded.idempotencyKey,
            ),
        )
    }

    private suspend fun deliver(event: T, attempt: Int) {
        idempotentDelivery.deliver(event, onEvent)
            .onSuccess { outcome -> logger.logDelivered(event, outcome) }
            .onFailure { error ->
                retryLaterOrPark(event, attempt)
                logger.logFailed(event, error)
            }
    }

    private suspend fun retryLaterOrPark(event: T, attempt: Int) {
        val dltEvent = EmbeddedDltEvent(originalEvent = event, attempt = attempt + 1, topic = dltTopic)
        if (dltEvent.isExhausted()) {
            parkOrRequeue(dltEvent)
        } else {
            topicQueueHolder.publish(dltEvent)
        }
    }

    private fun EmbeddedDltEvent.isExhausted(): Boolean {
        return DltRetry.isExhausted(attempt, maxAttempts)
    }

    private suspend fun parkOrRequeue(dltEvent: EmbeddedDltEvent) {
        transactionManager.transaction { park(dltEvent) }
            .onFailure {
                logger.error(
                    "Failed to persist exhausted event for topic: {}. Retrying. Error: {}",
                    topic,
                    it.message,
                )
                topicQueueHolder.publish(dltEvent.copy(attempt = dltEvent.attempt + 1))
            }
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
        )
    }

    private fun encode(event: Event<String>): ByteArray {
        return protoBuf.encodeToByteArray(protoBuf.serializersModule.serializer(type), event)
    }

    private companion object {
        const val FIRST_ATTEMPT = 0
    }
}
