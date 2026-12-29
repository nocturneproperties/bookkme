package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.EventStreaming.PublishOutcome
import com.bookk.core.data.eventstreaming.EventStreaming.RawProducer
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf

internal val encodedEventProtoBuf = ProtoBuf { encodeDefaults = true }

internal suspend inline fun <reified T : Event<String>> RawProducer<String>.publishEncoded(
    event: T,
): PublishOutcome<String> {
    return publishAll(listOf(encodedRecord(event)))
}

internal inline fun <reified T : Event<String>> encodedRecord(event: T): RawRecord<String> {
    return RawRecord(event.topic, event.partitionKey, encodedEventProtoBuf.encodeToByteArray(event))
}
