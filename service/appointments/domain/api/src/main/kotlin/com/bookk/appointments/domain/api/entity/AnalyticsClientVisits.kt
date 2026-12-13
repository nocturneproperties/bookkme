package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AnalyticsClientVisits(
    @ProtoNumber(1) val clientId: Uuid,
    @ProtoNumber(2) val visits: List<AnalyticsVisit>,
) {
    companion object {
        fun stub(
            clientId: Uuid = Uuid.random(),
            visits: List<AnalyticsVisit> = listOf(AnalyticsVisit.stub()),
        ): AnalyticsClientVisits {
            return AnalyticsClientVisits(clientId = clientId, visits = visits)
        }
    }
}
