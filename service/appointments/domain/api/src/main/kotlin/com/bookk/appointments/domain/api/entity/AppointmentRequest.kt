package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class AppointmentRequest(
    @ProtoNumber(1) override val id: Uuid,
    @ProtoNumber(2) override val initiatorUserId: Uuid,
    @ProtoNumber(3) override val businessId: Uuid,
    @ProtoNumber(4) override val employee: EmployeeSnapshot,
    @ProtoNumber(5) val client: RequestClientSnapshot,
    @ProtoNumber(6) val services: List<ServiceSnapshot>,
    @ProtoNumber(7) val status: AppointmentRequestStatus,
    @ProtoNumber(8) override val date: Instant,
    @ProtoNumber(9) val note: String,
    @ProtoNumber(10) val declineReason: String,
    @ProtoNumber(11) val businessName: String = "",
    @ProtoNumber(12) val createdAt: Instant,
    @ProtoNumber(13) val resolvedAt: Instant?,
    @ProtoNumber(14) val editedAt: Instant?,
    @ProtoNumber(15) val reference: Int = 0,
    @ProtoNumber(16) val conflicts: List<Appointment> = emptyList(),
) : AppointmentRepresentation {

    @Transient
    override val dateEnd = date + services.fold(0.minutes) { acc, service ->
        acc + service.duration
    }

    @Transient
    val totalAmount = services.map { it.price }.reduce { acc, price -> acc + price }

    fun requirePending() {
        when (status) {
            AppointmentRequestStatus.PENDING -> Unit

            AppointmentRequestStatus.APPROVED -> throw AppointmentRequestStatusError.AlreadyApproved()

            AppointmentRequestStatus.DECLINED,
            AppointmentRequestStatus.CANCELLED,
            -> throw AppointmentRequestStatusError.AlreadyDeclined()
        }
    }

    fun bookingDiffersFrom(other: AppointmentRequest): Boolean {
        val movesEmployee = employee.id != other.employee.id
        return movesEmployee || date != other.date || servicesDifferFrom(other)
    }

    fun isAwaitingAnswer(now: Instant): Boolean {
        return status == AppointmentRequestStatus.PENDING && dateEnd > now
    }

    fun isBlockedBy(appointment: Appointment, gap: Duration): Boolean {
        val sameEmployee = appointment.employee.id == employee.id
        return sameEmployee && appointment.date < dateEnd + gap && appointment.dateEnd > date - gap
    }

    fun servicesDifferFrom(other: AppointmentRequest): Boolean {
        return serviceCounts() != other.serviceCounts()
    }

    private fun serviceCounts(): Map<Uuid, Int> {
        return services.groupingBy { it.id }.eachCount()
    }

    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            initiatorUserId: Uuid = Uuid.random(),
            businessId: Uuid = Uuid.random(),
            date: Instant = Instant.fromEpochMilliseconds(0),
            employee: EmployeeSnapshot = EmployeeSnapshot.stub(),
            businessName: String = "",
            createdAt: Instant = Instant.fromEpochMilliseconds(0),
            resolvedAt: Instant? = null,
            editedAt: Instant? = null,
            reference: Int = BookingReference.stub(),
        ): AppointmentRequest {
            return AppointmentRequest(
                id = id,
                initiatorUserId = initiatorUserId,
                businessId = businessId,
                employee = employee,
                client = RequestClientSnapshot.stub(userId = initiatorUserId),
                services = listOf(ServiceSnapshot.stub()),
                status = AppointmentRequestStatus.PENDING,
                date = date,
                note = "Note",
                declineReason = "",
                businessName = businessName,
                createdAt = createdAt,
                resolvedAt = resolvedAt,
                editedAt = editedAt,
                reference = reference,
            )
        }
    }
}
