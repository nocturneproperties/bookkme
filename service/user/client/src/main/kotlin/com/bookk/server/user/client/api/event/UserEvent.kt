package com.bookk.server.user.client.api.event

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.PersonalEvent
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentChanges
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

sealed interface UserEvent : EventStreaming.Event<String> {
    @Serializable
    data class Updated(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val name: String,
        @ProtoNumber(3) val lastName: String,
        @ProtoNumber(4) val email: String,
        @ProtoNumber(5) val phone: String?,
        @ProtoNumber(6) val updatedAt: Instant,
        @ProtoNumber(9) val telegramUserId: Long?,
        @ProtoNumber(10) val telegramUsername: String?,
        @ProtoNumber(7) override val idempotencyKey: String = Uuid.random().toString(),
    ) : UserEvent, PersonalEvent {
        @ProtoNumber(8)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()
        override val occurredAt: Instant get() = updatedAt
        override val dataSubject: DataSubject get() = DataSubject.User(userId)

        companion object {
            const val TOPIC = "user.updated"
        }
    }

    @Serializable
    data class DataExportReady(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val expiresAt: Instant,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : UserEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "user.data_export_ready"
        }
    }

    @Serializable
    data class LegalDocumentAnnounced(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val document: LegalDocument,
        @ProtoNumber(3) val version: String,
        @ProtoNumber(4) val url: String,
        @ProtoNumber(5) val effectiveAt: Instant,
        @ProtoNumber(8) val changes: LegalDocumentChanges,
        @ProtoNumber(6) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(9) override val occurredAt: Instant = Clock.System.now(),
    ) : UserEvent {
        @ProtoNumber(7)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "user.legal_document_announced"
        }
    }
}
