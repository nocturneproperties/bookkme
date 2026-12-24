package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class AssignedRequestRef(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val businessId: Uuid,
    @ProtoNumber(3) val employeeId: Uuid,
) {
    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            businessId: Uuid = Uuid.random(),
            employeeId: Uuid = Uuid.random(),
        ): AssignedRequestRef {
            return AssignedRequestRef(id = id, businessId = businessId, employeeId = employeeId)
        }
    }
}
