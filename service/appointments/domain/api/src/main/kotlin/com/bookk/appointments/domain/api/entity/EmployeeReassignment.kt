package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class EmployeeReassignment(
    @ProtoNumber(1) val fromEmployeeId: Uuid,
    @ProtoNumber(2) val toEmployeeId: Uuid,
) {
    companion object {
        fun stub(
            fromEmployeeId: Uuid = Uuid.random(),
            toEmployeeId: Uuid = Uuid.random(),
        ): EmployeeReassignment {
            return EmployeeReassignment(fromEmployeeId = fromEmployeeId, toEmployeeId = toEmployeeId)
        }
    }
}
