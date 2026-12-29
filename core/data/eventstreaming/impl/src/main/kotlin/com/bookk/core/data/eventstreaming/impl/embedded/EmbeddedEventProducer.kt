package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.EventStreaming.PublishOutcome
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord

class EmbeddedEventProducer(
    private val topicQueueHolder: TopicQueueHolder<String>,
) : EventStreaming.RawProducer<String> {

    override suspend fun publish(topic: String, partitionKey: String?, payload: ByteArray) {
        val outcome = publishAll(listOf(RawRecord(topic, partitionKey, payload)))
        check(outcome.undelivered.isEmpty()) { "Could not deliver an event, topic: $topic" }
    }

    override suspend fun publishAll(records: List<RawRecord<String>>): PublishOutcome<String> {
        val deliveries = records.map { it to topicQueueHolder.publish(it.toEncodedEvent()) }
        val undelivered = deliveries.filterNot { (_, toSubscribers) -> toSubscribers.awaitAllSettled() }
        return PublishOutcome(undelivered.map { (record, _) -> record })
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
