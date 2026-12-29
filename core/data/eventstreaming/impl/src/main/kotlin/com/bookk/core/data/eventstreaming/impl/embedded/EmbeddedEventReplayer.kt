package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.impl.replayReadable
import io.ktor.util.logging.Logger

internal class EmbeddedEventReplayer(
    private val receivers: Map<String, EmbeddedEventReceiver<*>>,
    private val topicQueueHolder: TopicQueueHolder<String>,
    private val logger: Logger,
) {

    suspend fun replay(parked: ExhaustedEvent): Boolean {
        val receiver = receivers[parked.originalTopic] ?: return false
        return parked.replayReadable(logger) { payload -> publishToDlt(payload, receiver) }
    }

    private suspend fun publishToDlt(payload: ByteArray, receiver: EmbeddedEventReceiver<*>): Boolean {
        val event = receiver.decodeOrNull(payload) ?: return false
        topicQueueHolder.publish(
            EmbeddedDltEvent(originalEvent = event, attempt = NO_ATTEMPTS, topic = receiver.dltTopic),
        )
        return true
    }

    private fun EmbeddedEventReceiver<*>.decodeOrNull(payload: ByteArray): Event<String>? {
        return runCatching { decode(payload) }
            .onFailure { logger.error("Cannot replay an undecodable event, topic: {}. Error: {}", topic, it.message) }
            .getOrNull()
    }

    private companion object {
        const val NO_ATTEMPTS = 0
    }
}
