package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.data.eventstreaming.Publication

class EmbeddedEventProducer(
    private val topicQueueHolder: TopicQueueHolder<String>,
) : EventStreaming.RawProducer<String> {

    override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
        val publication = publishAll(listOf(RawRecord(topic, partitionKey, payload))).single()
        check(publication.awaitSettled()) { "Could not deliver an event, topic: $topic" }
    }

    override suspend fun publishAll(records: List<RawRecord<String>>): List<Publication> {
        return records.map { DeliveryToSubscribers(topicQueueHolder.publish(it.toEncodedEvent())) }
    }

    private fun RawRecord<String>.toEncodedEvent(): EmbeddedEncodedEvent {
        return EmbeddedEncodedEvent(
            topic = topic,
            partitionKey = partitionKey,
            payload = payload,
            dataSubject = dataSubject,
            trace = trace,
        )
    }
}
