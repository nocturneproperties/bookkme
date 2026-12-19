package com.bookk.server.appointments.client.api.export

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class AppointmentsUserDataExport(
    @ProtoNumber(1) val appointments: List<AppointmentExport>,
    @ProtoNumber(2) val requests: List<AppointmentRequestExport>,
    @ProtoNumber(3) val savedBusinesses: List<SavedBusinessExport> = emptyList(),
) {
    @Serializable
    enum class Role {
        @ProtoNumber(0)
        CLIENT,

        @ProtoNumber(1)
        EMPLOYEE,

        @ProtoNumber(2)
        BOOKER,
    }

    @Serializable
    data class AppointmentExport(
        @ProtoNumber(1) val id: Uuid,
        @ProtoNumber(2) val businessId: Uuid,
        @ProtoNumber(3) val businessName: String,
        @ProtoNumber(4) val roles: List<Role>,
        @ProtoNumber(5) val start: Instant,
        @ProtoNumber(6) val end: Instant,
        @ProtoNumber(7) val status: String,
        @ProtoNumber(8) val services: List<ServiceExport>,
        @ProtoNumber(9) val employeeName: String,
        @ProtoNumber(10) val client: ClientDetailsExport?,
        @ProtoNumber(11) val cancellationReason: String?,
        @ProtoNumber(12) val priceAdjustment: PriceAdjustmentExport?,
        @ProtoNumber(13) val completedBy: String?,
        @ProtoNumber(14) val employeeErased: Boolean = false,
        @ProtoNumber(15) val createdAt: Instant,
        @ProtoNumber(16) val requestedAt: Instant?,
        @ProtoNumber(17) val resolvedAt: Instant?,
        @ProtoNumber(18) val reference: Int = 0,
    ) {
        companion object {
            fun stub(
                id: Uuid = Uuid.random(),
                businessId: Uuid = Uuid.random(),
                businessName: String = "Studio",
                roles: List<Role> = listOf(Role.CLIENT),
                start: Instant = Instant.fromEpochMilliseconds(0),
                end: Instant = Instant.fromEpochMilliseconds(0),
                status: String = "SCHEDULED",
                services: List<ServiceExport> = emptyList(),
                employeeName: String = "Olena Koval",
                client: ClientDetailsExport? = null,
                cancellationReason: String? = null,
                priceAdjustment: PriceAdjustmentExport? = null,
                completedBy: String? = null,
                createdAt: Instant = Instant.fromEpochMilliseconds(0),
                requestedAt: Instant? = null,
                resolvedAt: Instant? = null,
                reference: Int = 0,
            ): AppointmentExport {
                return AppointmentExport(
                    id,
                    businessId,
                    businessName,
                    roles,
                    start,
                    end,
                    status,
                    services,
                    employeeName,
                    client,
                    cancellationReason,
                    priceAdjustment,
                    completedBy,
                    createdAt = createdAt,
                    requestedAt = requestedAt,
                    resolvedAt = resolvedAt,
                    reference = reference,
                )
            }
        }
    }

    @Serializable
    data class AppointmentRequestExport(
        @ProtoNumber(1) val id: Uuid,
        @ProtoNumber(2) val businessId: Uuid,
        @ProtoNumber(3) val businessName: String,
        @ProtoNumber(4) val roles: List<Role>,
        @ProtoNumber(5) val start: Instant,
        @ProtoNumber(6) val end: Instant,
        @ProtoNumber(7) val status: String,
        @ProtoNumber(8) val services: List<ServiceExport>,
        @ProtoNumber(9) val employeeName: String,
        @ProtoNumber(10) val client: ClientDetailsExport?,
        @ProtoNumber(11) val declineReason: String?,
        @ProtoNumber(12) val createdAt: Instant,
        @ProtoNumber(13) val resolvedAt: Instant?,
        @ProtoNumber(14) val editedAt: Instant?,
        @ProtoNumber(15) val reference: Int = 0,
    ) {
        companion object {
            fun stub(
                id: Uuid = Uuid.random(),
                businessId: Uuid = Uuid.random(),
                businessName: String = "Studio",
                roles: List<Role> = listOf(Role.CLIENT),
                start: Instant = Instant.fromEpochMilliseconds(0),
                end: Instant = Instant.fromEpochMilliseconds(0),
                status: String = "PENDING",
                services: List<ServiceExport> = emptyList(),
                employeeName: String = "Olena Koval",
                client: ClientDetailsExport? = null,
                declineReason: String? = null,
                createdAt: Instant = Instant.fromEpochMilliseconds(0),
                resolvedAt: Instant? = null,
                editedAt: Instant? = null,
                reference: Int = 0,
            ): AppointmentRequestExport {
                return AppointmentRequestExport(
                    id,
                    businessId,
                    businessName,
                    roles,
                    start,
                    end,
                    status,
                    services,
                    employeeName,
                    client,
                    declineReason,
                    createdAt,
                    resolvedAt,
                    editedAt,
                    reference,
                )
            }
        }
    }

    @Serializable
    data class ServiceExport(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(2) val price: String,
        @ProtoNumber(3) val durationMinutes: Long,
        @ProtoNumber(4) val groupName: String,
    )

    @Serializable
    data class ClientDetailsExport(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(2) val phone: String?,
        @ProtoNumber(3) val email: String?,
        @ProtoNumber(4) val note: String?,
        @ProtoNumber(5) val clientNote: String?,
    )

    @Serializable
    data class SavedBusinessExport(
        @ProtoNumber(1) val businessId: Uuid,
        @ProtoNumber(2) val businessName: String,
        @ProtoNumber(3) val savedAt: Instant,
    )

    @Serializable
    data class PriceAdjustmentExport(
        @ProtoNumber(1) val price: String,
        @ProtoNumber(2) val additionalServices: List<ServiceExport>,
        @ProtoNumber(3) val reason: String?,
    )

    companion object {
        fun stub(
            appointments: List<AppointmentExport> = emptyList(),
            requests: List<AppointmentRequestExport> = emptyList(),
            savedBusinesses: List<SavedBusinessExport> = emptyList(),
        ) = AppointmentsUserDataExport(appointments, requests, savedBusinesses)
    }
}
