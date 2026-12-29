package com.bookk.core.data.eventstreaming.impl

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.encoding.encodeStructure
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

private const val TIME_FIELD = "occurredAt"

internal fun ProtoBuf.datedPayload(event: SerialDescriptor, payload: ByteArray, parkedAt: Instant): ByteArray {
    val fieldNumber = event.timeFieldNumber() ?: return payload
    return encodeToByteArray(TimeFieldSerializer(fieldNumber), parkedAt) + payload
}

private fun SerialDescriptor.timeFieldNumber(): Int? {
    val index = getElementIndex(TIME_FIELD)
    if (index == CompositeDecoder.UNKNOWN_NAME) return null

    val declared = getElementAnnotations(index).filterIsInstance<ProtoNumber>().singleOrNull()
    return declared?.number ?: (index + 1)
}

private class TimeFieldSerializer(fieldNumber: Int) : KSerializer<Instant> {
    private val time = Instant.serializer()

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ParkedEventTime") {
        element(TIME_FIELD, time.descriptor, annotations = listOf(ProtoNumber(fieldNumber)))
    }

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeStructure(descriptor) { encodeSerializableElement(descriptor, 0, time, value) }
    }

    override fun deserialize(decoder: Decoder): Instant = decoder.decodeStructure(descriptor) {
        decodeElementIndex(descriptor)
        decodeSerializableElement(descriptor, 0, time)
    }
}
