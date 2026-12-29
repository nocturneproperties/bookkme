package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventIdempotencyStorage
import com.bookk.core.data.eventstreaming.EventStreaming.Consumer
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.impl.IdempotentDelivery
import com.bookk.core.data.eventstreaming.startAt
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.runCatchingUnlessCancelled
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.collections.ConcurrentMap
import io.ktor.util.logging.KtorSimpleLogger
import io.ktor.util.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.protobuf.ProtoBuf
import kotlin.reflect.KType
import kotlin.time.Duration.Companion.milliseconds

class EmbeddedEventConsumer(
    private val topicQueueHolder: TopicQueueHolder<String>,
    private val protoBuf: ProtoBuf,
    private val exhaustedEventDataSource: ExhaustedEventDataSource,
    private val transactionManager: TransactionManager,
    eventIdempotencyStorage: EventIdempotencyStorage,
    private val consumerGroup: String,
    private val maxAttempts: Int = DltRetry.DEFAULT_MAX_ATTEMPTS,
) : Consumer<String> {

    private val logger = KtorSimpleLogger("EmbeddedEventConsumer")
    private val idempotentDelivery = IdempotentDelivery(consumerGroup, eventIdempotencyStorage, logger)
    private val receivers = ConcurrentMap<String, EmbeddedEventReceiver<*>>()
    private val replayer = EmbeddedEventReplayer(receivers, topicQueueHolder, logger)

    @Volatile
    private var isSubscribed = false

    override fun <T : Event<String>> registerReceiver(
        topic: String,
        type: KType,
        onEvent: suspend (T) -> Unit,
    ): Consumer<String> {
        receivers[topic] = EmbeddedEventReceiver(
            topic = topic,
            dltTopic = DltRetry.dltTopic(topic, consumerGroup),
            type = type,
            onEvent = onEvent,
            protoBuf = protoBuf,
            idempotentDelivery = idempotentDelivery,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            maxAttempts = maxAttempts,
            logger = logger,
        )
        return this
    }

    override fun start(scope: CoroutineScope): Job {
        val deliveries = receivers.values.flatMap {
            listOf(
                deliveriesOf(it.topic, it, scope),
                deliveriesOf(it.dltTopic, it, scope),
            )
        }
        isSubscribed = true
        return deliveries.merge().launchIn(scope)
    }

    override suspend fun replay(parked: ExhaustedEvent): Publication? {
        if (!isSubscribed) return null
        return replayer.replay(parked)
    }

    private fun deliveriesOf(
        topic: String,
        receiver: EmbeddedEventReceiver<*>,
        scope: CoroutineScope,
    ): Flow<Delivery<String>> {
        return topicQueueHolder.subscribe(topic)
            .receiveAsFlow()
            .onEach { delivery -> withContext(traceOf(delivery.event)) { settle(delivery, receiver, scope) } }
    }

    private fun traceOf(event: Event<String>): Trace {
        return when (event) {
            is EmbeddedDltEvent -> event.trace ?: Trace.startAt(event.originalEvent)
            is EmbeddedEncodedEvent -> event.trace ?: Trace.startAt(event)
            else -> Trace.startAt(event)
        }
    }

    private suspend fun settle(delivery: Delivery<String>, receiver: EmbeddedEventReceiver<*>, scope: CoroutineScope) {
        val result = runCatchingUnlessCancelled { receiver.receive(delivery.event) }
            .getOrElse { error ->
                logger.logUnsettled(receiver.topic, error)
                return delivery.giveUp()
            }
        when (result) {
            is ReceiveResult.Settled -> delivery.settle()
            is ReceiveResult.RetryLater -> scope.launch { requeueAfterBackoff(delivery, result.dltEvent) }
        }
    }

    private suspend fun requeueAfterBackoff(delivery: Delivery<String>, dltEvent: EmbeddedDltEvent) {
        delay(DltRetry.backoffMillis(dltEvent.attempt).milliseconds)
        topicQueueHolder.requeue(delivery.retriedAs(dltEvent))
    }

    private fun Logger.logUnsettled(topic: String, error: Throwable) {
        error("Could neither handle nor park an event, keeping it, topic: {}. Error: {}", topic, error.causeTypes())
    }
}
