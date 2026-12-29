package com.bookk.core.data.eventstreaming

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class DataSubjectIds(
    @ProtoNumber(1) val userId: Uuid?,
    @ProtoNumber(2) val clientId: Uuid?,
) {
    fun toDataSubject(): DataSubject? {
        if (clientId != null) return DataSubject.Client(clientId, userId)
        return userId?.let(DataSubject::User)
    }

    companion object {
        fun of(subject: DataSubject): DataSubjectIds {
            return when (subject) {
                is DataSubject.User -> DataSubjectIds(userId = subject.userId, clientId = null)
                is DataSubject.Client -> DataSubjectIds(userId = subject.userId, clientId = subject.clientId)
            }
        }
    }
}
