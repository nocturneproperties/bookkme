package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.DltRetry
import com.bookk.core.data.eventstreaming.EventIdempotencyStorage
import com.bookk.core.data.eventstreaming.EventStreaming.Consumer
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.ExhaustedEventDataSource
import com.bookk.core.data.eventstreaming.impl.IdempotentDelivery
import com.bookk.core.data.eventstreaming.impl.logFailed
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.runCatchingUnlessCancelled
import io.ktor.util.collections.ConcurrentMap
import io.ktor.util.logging.KtorSimpleLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.protobuf.ProtoBuf
import kotlin.reflect.KType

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
            topicQueueHolder = topicQueueHolder,
            exhaustedEventDataSource = exhaustedEventDataSource,
            transactionManager = transactionManager,
            maxAttempts = maxAttempts,
            logger = logger,
        )
        return this
    }

    override fun start(scope: CoroutineScope): Job {
        val events = receivers.values.flatMap {
            listOf(
                eventsOf(it.topic, it),
                eventsOf(it.dltTopic, it),
            )
        }
        isSubscribed = true
        return events.merge().launchIn(scope)
    }

    override suspend fun replay(parked: ExhaustedEvent): Boolean {
        if (!isSubscribed) return false
        return replayer.replay(parked)
    }

    private fun eventsOf(topic: String, receiver: EmbeddedEventReceiver<*>): Flow<Event<String>> {
        return topicQueueHolder.subscribe(topic)
            .receiveAsFlow()
            .onEach { event ->
                runCatchingUnlessCancelled { receiver.receive(event) }
                    .onFailure { error -> logger.logFailed(event, error) }
            }
    }
}
