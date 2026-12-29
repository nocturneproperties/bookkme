package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.Publication
import com.bookk.core.data.eventstreaming.impl.replayReadable
import com.bookk.core.log.causeTypes
import com.bookk.core.trace.Trace
import io.ktor.util.logging.Logger

internal class EmbeddedEventReplayer(
    private val receivers: Map<String, EmbeddedEventReceiver<*>>,
    private val topicQueueHolder: TopicQueueHolder<String>,
    private val logger: Logger,
) {

    suspend fun replay(parked: ExhaustedEvent): Publication? {
        val receiver = receivers[parked.originalTopic] ?: return null
        return parked.replayReadable(logger) { payload ->
            publishToDlt(parked, receiver.datedPayload(payload, parked.parkedAt), receiver)
        }
    }

    private suspend fun publishToDlt(
        parked: ExhaustedEvent,
        payload: ByteArray,
        receiver: EmbeddedEventReceiver<*>,
    ): Publication? {
        val event = receiver.decodeOrNull(payload) ?: return null
        val dltEvent = EmbeddedDltEvent(
            originalEvent = event,
            attempt = NO_ATTEMPTS,
            delayedAttempts = parked.delayedAttempts + 1,
            topic = receiver.dltTopic,
            trace = Trace.current(),
        )
        return DeliveryToSubscribers(topicQueueHolder.publish(dltEvent))
    }

    private fun EmbeddedEventReceiver<*>.decodeOrNull(payload: ByteArray): Event<String>? {
        return runCatching { decode(payload) }
            .onFailure {
                logger.error("Cannot replay an undecodable event, topic: {}. Error: {}", topic, it.causeTypes())
            }
            .getOrNull()
    }

    private companion object {
        const val NO_ATTEMPTS = 0
    }
}
