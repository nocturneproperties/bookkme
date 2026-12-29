package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.EventStreaming.RawProducer
import com.bookk.core.data.eventstreaming.EventStreaming.RawRecord
import com.bookk.core.trace.Trace
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf

internal val encodedEventProtoBuf = ProtoBuf { encodeDefaults = true }

internal suspend inline fun <reified T : Event<String>> RawProducer<String>.publishEncoded(
    event: T,
    trace: Trace? = null,
): Boolean {
    return publishAll(listOf(encodedRecord(event, trace))).single().awaitSettled()
}

internal inline fun <reified T : Event<String>> encodedRecord(
    event: T,
    trace: Trace? = null,
): RawRecord<String> {
    val payload = encodedEventProtoBuf.encodeToByteArray(event)
    return RawRecord(event.topic, event.partitionKey, payload, trace = trace)
}
