package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.ExhaustedEvent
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
        return parked.replayReadable(logger) { payload -> sendToDlt(payload, receiver) }
    }

    private suspend fun sendToDlt(payload: ByteArray, receiver: KafkaEventReceiver<*>): Boolean {
        if (!receiver.canDecode(payload)) return false
        dltProducer.send(DltEvent(payload = payload, originalTopic = receiver.topic, topic = receiver.dltTopic))
        return true
    }

    private fun KafkaEventReceiver<*>.canDecode(payload: ByteArray): Boolean {
        return runCatching { decode(payload) }
            .onFailure { logger.error("Cannot replay an undecodable event, topic: {}. Error: {}", topic, it.message) }
            .isSuccess
    }
}
