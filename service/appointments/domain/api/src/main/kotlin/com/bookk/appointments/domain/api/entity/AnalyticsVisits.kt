package com.bookk.appointments.domain.api.entity

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AnalyticsVisits(
    @ProtoNumber(1) val currency: String,
    @ProtoNumber(2) val scale: Int,
    @ProtoNumber(3) val full: Boolean,
    @ProtoNumber(4) val visitsFrom: LocalDate?,
    @ProtoNumber(5) val syncToken: String,
    @ProtoNumber(6) val employeeIds: List<Uuid>,
    @ProtoNumber(7) val clients: List<AnalyticsClientVisits>,
    @ProtoNumber(8) val scheduledClientIds: List<Uuid>,
) {
    companion object {
        fun stub(
            currency: String = "USD",
            scale: Int = 2,
            full: Boolean = true,
            visitsFrom: LocalDate? = null,
            syncToken: String = AnalyticsSyncToken.stub().encode(),
            employeeIds: List<Uuid> = emptyList(),
            clients: List<AnalyticsClientVisits> = emptyList(),
            scheduledClientIds: List<Uuid> = emptyList(),
        ): AnalyticsVisits {
            return AnalyticsVisits(
                currency = currency,
                scale = scale,
                full = full,
                visitsFrom = visitsFrom,
                syncToken = syncToken,
                employeeIds = employeeIds,
                clients = clients,
                scheduledClientIds = scheduledClientIds,
            )
        }
    }
}
