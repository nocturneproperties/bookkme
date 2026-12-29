package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord

class EmbeddedEventProducer(
    private val topicQueueHolder: TopicQueueHolder<String>,
) : EventStreaming.RawProducer<String> {

    override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
        publishAll(listOf(RawRecord(topic, partitionKey, payload)))
    }

    override suspend fun publishAll(records: List<RawRecord<String>>) {
        records.forEach { topicQueueHolder.publish(it.toEncodedEvent()) }
    }

    private fun RawRecord<String>.toEncodedEvent(): EmbeddedEncodedEvent {
        return EmbeddedEncodedEvent(
            topic = topic,
            partitionKey = partitionKey,
            payload = payload,
            dataSubject = dataSubject,
        )
    }
}
