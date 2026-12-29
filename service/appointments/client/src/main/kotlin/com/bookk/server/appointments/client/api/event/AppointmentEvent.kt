package com.bookk.server.appointments.client.api.event

import com.bookk.core.data.eventstreaming.EventStreaming
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentEvent : EventStreaming.Event<String> {

    @Serializable
    data class RequestCreated(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(3) val employeeUserId: Uuid,
        @ProtoNumber(5) val from: Instant,
        @ProtoNumber(6) val to: Instant,
        @ProtoNumber(7) val timeZone: TimeZone,
        @ProtoNumber(10) val price: String,
        @ProtoNumber(15) val requestId: Uuid,
        @ProtoNumber(16) val businessId: Uuid,
        @ProtoNumber(11) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(14) val serviceNames: List<String> = emptyList(),
        @ProtoNumber(17) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(12)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.request_created"
        }
    }

    @Serializable
    data class RequestResolved(
        @ProtoNumber(1) val requestId: Uuid,
        @ProtoNumber(2) val employeeUserId: Uuid,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.request_resolved"
        }
    }

    @Serializable
    data class RequestApproved(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(3) val employeeUserId: Uuid,
        @ProtoNumber(5) val from: Instant,
        @ProtoNumber(6) val to: Instant,
        @ProtoNumber(7) val timeZone: TimeZone,
        @ProtoNumber(8) val businessName: String,
        @ProtoNumber(9) val address: String,
        @ProtoNumber(10) val price: String,
        @ProtoNumber(13) val appointmentId: Uuid,
        @ProtoNumber(14) val businessId: Uuid,
        @ProtoNumber(11) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(15) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(12)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.request_approved"
        }
    }

    @Serializable
    data class RequestRejected(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(3) val employeeUserId: Uuid,
        @ProtoNumber(5) val from: Instant,
        @ProtoNumber(6) val to: Instant,
        @ProtoNumber(7) val timeZone: TimeZone,
        @ProtoNumber(9) val businessName: String,
        @ProtoNumber(10) val price: String,
        @ProtoNumber(11) val declineReason: String,
        @ProtoNumber(14) val requestId: Uuid,
        @ProtoNumber(15) val businessId: Uuid,
        @ProtoNumber(12) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(16) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(13)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.request_rejected"
        }
    }

    @Serializable
    data class Cancelled(
        @ProtoNumber(1) val clientUserId: Uuid?,
        @ProtoNumber(3) val employeeUserId: Uuid,
        @ProtoNumber(5) val from: Instant,
        @ProtoNumber(6) val to: Instant,
        @ProtoNumber(7) val timeZone: TimeZone,
        @ProtoNumber(9) val businessName: String,
        @ProtoNumber(10) val price: String,
        @ProtoNumber(11) val reason: String,
        @ProtoNumber(15) val appointmentId: Uuid,
        @ProtoNumber(16) val businessId: Uuid,
        @ProtoNumber(12) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(14) val reasonKind: CancellationReasonKind = CancellationReasonKind.STATED,
        @ProtoNumber(17) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(13)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.cancelled"
        }
    }

    @Serializable
    data class CancelledForDeletedClient(
        @ProtoNumber(1) val employeeUserId: Uuid,
        @ProtoNumber(2) val from: Instant,
        @ProtoNumber(3) val to: Instant,
        @ProtoNumber(4) val timeZone: TimeZone,
        @ProtoNumber(5) val businessName: String,
        @ProtoNumber(9) val appointmentId: Uuid,
        @ProtoNumber(10) val businessId: Uuid,
        @ProtoNumber(6) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(11) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(7)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.cancelled_for_deleted_client"
        }
    }

    @Serializable
    data class LeftWithoutEmployee(
        @ProtoNumber(1) val recipientUserId: Uuid,
        @ProtoNumber(2) val businessId: Uuid,
        @ProtoNumber(3) val businessName: String,
        @ProtoNumber(4) val employeeId: Uuid,
        @ProtoNumber(5) val appointmentCount: Int,
        @ProtoNumber(6) val requestCount: Int,
        @ProtoNumber(7) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(9) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(8)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.left_without_employee"
        }
    }

    @Serializable
    data class Reassigned(
        @ProtoNumber(1) val recipientUserId: Uuid,
        @ProtoNumber(2) val role: ReassignmentRole,
        @ProtoNumber(3) val appointmentId: Uuid,
        @ProtoNumber(4) val businessId: Uuid,
        @ProtoNumber(5) val from: Instant,
        @ProtoNumber(6) val to: Instant,
        @ProtoNumber(7) val timeZone: TimeZone,
        @ProtoNumber(8) val businessName: String,
        @ProtoNumber(9) val serviceNames: List<String>,
        @ProtoNumber(10) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(13) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(11)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.reassigned"
        }
    }

    @Serializable
    data class Changed(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(2) val appointmentId: Uuid,
        @ProtoNumber(3) val businessId: Uuid,
        @ProtoNumber(4) val from: Instant,
        @ProtoNumber(5) val to: Instant,
        @ProtoNumber(6) val previousFrom: Instant,
        @ProtoNumber(7) val servicesChanged: Boolean,
        @ProtoNumber(8) val timeZone: TimeZone,
        @ProtoNumber(9) val businessName: String,
        @ProtoNumber(10) val serviceNames: List<String>,
        @ProtoNumber(11) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(13) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(12)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.changed"
        }
    }

    @Serializable
    data class RequestUpdated(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(2) val requestId: Uuid,
        @ProtoNumber(3) val businessId: Uuid,
        @ProtoNumber(4) val from: Instant,
        @ProtoNumber(5) val to: Instant,
        @ProtoNumber(6) val timeZone: TimeZone,
        @ProtoNumber(7) val businessName: String,
        @ProtoNumber(8) val serviceNames: List<String>,
        @ProtoNumber(11) val previousFrom: Instant,
        @ProtoNumber(12) val servicesChanged: Boolean,
        @ProtoNumber(13) val employeeChanged: Boolean,
        @ProtoNumber(9) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(14) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(10)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.request_updated"
        }
    }

    @Serializable
    data class Reminder(
        @ProtoNumber(1) val clientUserId: Uuid,
        @ProtoNumber(2) val appointmentId: Uuid,
        @ProtoNumber(3) val businessId: Uuid,
        @ProtoNumber(4) val from: Instant,
        @ProtoNumber(5) val to: Instant,
        @ProtoNumber(6) val timeZone: TimeZone,
        @ProtoNumber(7) val businessName: String,
        @ProtoNumber(8) val address: String,
        @ProtoNumber(9) val serviceNames: List<String> = emptyList(),
        @ProtoNumber(10) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(12) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(11)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.reminder"
        }
    }

    @Serializable
    data class EmployeeReminder(
        @ProtoNumber(1) val employeeUserId: Uuid,
        @ProtoNumber(2) val appointmentId: Uuid,
        @ProtoNumber(3) val businessId: Uuid,
        @ProtoNumber(4) val from: Instant,
        @ProtoNumber(5) val to: Instant,
        @ProtoNumber(6) val timeZone: TimeZone,
        @ProtoNumber(7) val businessName: String,
        @ProtoNumber(8) val serviceNames: List<String> = emptyList(),
        @ProtoNumber(9) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(11) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(10)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.employee_reminder"
        }
    }

    @Serializable
    data class EmployeeDaySummary(
        @ProtoNumber(1) val employeeUserId: Uuid,
        @ProtoNumber(2) val businessId: Uuid,
        @ProtoNumber(3) val businessName: String,
        @ProtoNumber(4) val timeZone: TimeZone,
        @ProtoNumber(5) val date: LocalDate,
        @ProtoNumber(6) val appointmentCount: Int,
        @ProtoNumber(7) val firstStart: Instant,
        @ProtoNumber(8) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(10) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(9)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "appointment.employee_day_summary"
        }
    }

    @Serializable
    data class ClientVisitBooked(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val clientId: Uuid,
        @ProtoNumber(3) val visitEnd: Instant,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) override val occurredAt: Instant = Clock.System.now(),
    ) : AppointmentEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = clientId.toString()

        companion object {
            const val TOPIC = "appointment.client_visit_booked"
        }
    }
}

@Serializable
enum class CancellationReasonKind {
    @ProtoNumber(1)
    STATED,

    @ProtoNumber(2)
    CLIENT_REMOVED,

    @ProtoNumber(3)
    EMPLOYEE_DELETED,
}

@Serializable
enum class ReassignmentRole {
    @ProtoNumber(1)
    CLIENT,

    @ProtoNumber(2)
    EMPLOYEE,

    @ProtoNumber(3)
    PREVIOUS_EMPLOYEE,
}
