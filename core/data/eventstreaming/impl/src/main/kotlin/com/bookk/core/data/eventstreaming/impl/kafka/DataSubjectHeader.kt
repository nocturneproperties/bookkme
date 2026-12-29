package com.bookk.core.data.eventstreaming.impl.kafka

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import kotlinx.serialization.protobuf.ProtoBuf
import org.apache.kafka.common.header.Headers

internal const val DATA_SUBJECT_HEADER = "data-subject"

internal fun Headers.addDataSubject(subject: DataSubject, protoBuf: ProtoBuf) {
    add(DATA_SUBJECT_HEADER, protoBuf.encodeToByteArray(DataSubjectIds.serializer(), DataSubjectIds.of(subject)))
}

internal fun Headers.dataSubjectIds(protoBuf: ProtoBuf): DataSubjectIds? {
    val encoded = lastHeader(DATA_SUBJECT_HEADER)?.value() ?: return null
    return runCatching { protoBuf.decodeFromByteArray(DataSubjectIds.serializer(), encoded) }.getOrNull()
}
