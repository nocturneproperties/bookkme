package com.bookk.server.business.client.api.event

import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.PersonalEvent
import com.bookk.server.business.client.api.BusinessDTO
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface BusinessEvent : EventStreaming.Event<String> {

    @Serializable
    data class Deleted(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(4) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        companion object {
            const val TOPIC = "business.deleted"
        }
    }

    @Serializable
    data class DemoBusinessSeeded(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val ownerUserId: Uuid,
        @ProtoNumber(3) val employeeId: Uuid,
        @ProtoNumber(4) val serviceIds: List<Uuid>,
        @ProtoNumber(5) val clientIds: List<Uuid>,
        @ProtoNumber(6) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(8) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent {
        @ProtoNumber(7)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        companion object {
            const val TOPIC = "business.demo_business_seeded"
        }
    }

    @Serializable
    data class Updated(
        @ProtoNumber(1) val business: BusinessDTO,
        @ProtoNumber(2) val updatedAt: Instant,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
    ) : BusinessEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = business.id.toString()
        override val occurredAt: Instant get() = updatedAt

        companion object {
            const val TOPIC = "business.updated"
        }
    }

    @Serializable
    data class EmployeeInvitationRedeemed(
        @ProtoNumber(1) val inviterUserId: Uuid,
        @ProtoNumber(2) val employeeUserId: Uuid,
        @ProtoNumber(3) val employeeName: String,
        @ProtoNumber(4) val businessId: Uuid,
        @ProtoNumber(5) val businessName: String,
        @ProtoNumber(8) val employeeId: Uuid,
        @ProtoNumber(6) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(9) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent, PersonalEvent {
        @ProtoNumber(7)
        override val topic: String = TOPIC

        override val dataSubject: DataSubject get() = DataSubject.User(employeeUserId)

        companion object {
            const val TOPIC = "business.employee_invitation_redeemed"
        }
    }

    @Serializable
    data class EmployeeLeaving(
        @ProtoNumber(1) val recipientUserId: Uuid,
        @ProtoNumber(2) val employeeUserId: Uuid,
        @ProtoNumber(3) val employeeId: Uuid,
        @ProtoNumber(4) val employeeName: String,
        @ProtoNumber(5) val businessId: Uuid,
        @ProtoNumber(6) val businessName: String,
        @ProtoNumber(7) val leavesAt: Instant,
        @ProtoNumber(8) val timeZone: TimeZone,
        @ProtoNumber(9) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(11) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent, PersonalEvent {
        @ProtoNumber(10)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        override val dataSubject: DataSubject get() = DataSubject.User(employeeUserId)

        companion object {
            const val TOPIC = "business.employee_leaving"
        }
    }

    @Serializable
    data class EmployeeStaying(
        @ProtoNumber(1) val recipientUserId: Uuid,
        @ProtoNumber(2) val employeeUserId: Uuid,
        @ProtoNumber(3) val employeeId: Uuid,
        @ProtoNumber(4) val employeeName: String,
        @ProtoNumber(5) val businessId: Uuid,
        @ProtoNumber(6) val businessName: String,
        @ProtoNumber(7) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(9) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent, PersonalEvent {
        @ProtoNumber(8)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        override val dataSubject: DataSubject get() = DataSubject.User(employeeUserId)

        companion object {
            const val TOPIC = "business.employee_staying"
        }
    }

    @Serializable
    data class EmployeePermissionsChanged(
        @ProtoNumber(1) val employeeUserId: Uuid,
        @ProtoNumber(2) val businessId: Uuid,
        @ProtoNumber(3) val permissions: BusinessPermissions,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) val suspended: Boolean = false,
        @ProtoNumber(7) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        companion object {
            const val TOPIC = "business.employee_permissions_changed"
        }
    }

    @Serializable
    data class ClientLinked(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val clientId: Uuid,
        @ProtoNumber(3) val userId: Uuid,
        @ProtoNumber(7) val details: ClientDetails?,
        @ProtoNumber(4) val mergedClientIds: List<Uuid> = emptyList(),
        @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(8) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent, PersonalEvent {
        @ProtoNumber(6)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        override val dataSubject: DataSubject get() = DataSubject.Client(clientId, userId)

        companion object {
            const val TOPIC = "business.client_linked"
        }
    }

    @Serializable
    data class ClientUpdated(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val clientId: Uuid,
        @ProtoNumber(3) val userId: Uuid?,
        @ProtoNumber(4) val details: ClientDetails,
        @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(7) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent, PersonalEvent {
        @ProtoNumber(6)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        override val dataSubject: DataSubject get() = DataSubject.Client(clientId, userId)

        companion object {
            const val TOPIC = "business.client_updated"
        }
    }

    @Serializable
    data class ClientDeleted(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val clientId: Uuid,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        companion object {
            const val TOPIC = "business.client_deleted"
        }
    }

    @Serializable
    data class ExportReady(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val ownerUserId: Uuid,
        @ProtoNumber(3) val expiresAt: Instant,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) override val occurredAt: Instant = Clock.System.now(),
    ) : BusinessEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = businessId.toString()

        companion object {
            const val TOPIC = "business.export_ready"
        }
    }
}
