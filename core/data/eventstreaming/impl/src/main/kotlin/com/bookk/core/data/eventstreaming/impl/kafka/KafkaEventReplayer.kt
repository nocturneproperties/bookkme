package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.ExhaustedEvent
import com.bookk.core.data.eventstreaming.dataSubjectOrNull
import com.bookk.core.data.eventstreaming.impl.replayReadable
import com.bookk.core.data.eventstreaming.send
import io.ktor.util.logging.Logger

internal class KafkaEventReplayer(
    private val receivers: Map<String, KafkaEventReceiver<*>>,
    private val dltProducer: EventStreaming.Producer<String>,
    private val logger: Logger,
) {

    suspend fun replay(parked: ExhaustedEvent): Boolean {
        val receiver = receivers[parked.originalTopic] ?: return false
        return parked.replayReadable(logger) { payload -> sendToDlt(parked, payload, receiver) }
    }

    private suspend fun sendToDlt(
        parked: ExhaustedEvent,
        payload: ByteArray,
        receiver: KafkaEventReceiver<*>,
    ): Boolean {
        val event = receiver.decodeOrNull(payload) ?: return false
        val dltEvent = DltEvent(
            payload = payload,
            originalTopic = receiver.topic,
            topic = receiver.dltTopic,
            dataSubject = event.dataSubjectOrNull()?.let(DataSubjectIds::of),
            delayedAttempts = parked.delayedAttempts + 1,
        )
        dltProducer.send(dltEvent)
        return true
    }

    private fun KafkaEventReceiver<*>.decodeOrNull(payload: ByteArray): Event<String>? {
        return runCatching { decode(payload) }
            .onFailure { logger.error("Cannot replay an undecodable event, topic: {}. Error: {}", topic, it.message) }
            .getOrNull()
    }
}
