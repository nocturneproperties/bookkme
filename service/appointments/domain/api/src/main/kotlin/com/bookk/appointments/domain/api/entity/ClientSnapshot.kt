package com.bookk.appointments.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class ClientSnapshot(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val fullName: String,
    @ProtoNumber(3) val phone: String?,
    @ProtoNumber(4) val email: String?,
    @ProtoNumber(5) val userId: Uuid?,
    @ProtoNumber(6) val erased: Boolean = false,
    @Transient val detailsUpdatedAt: Instant? = null,
) {
    companion object {
        fun stub(userId: Uuid? = Uuid.random()) = ClientSnapshot(
            id = Uuid.random(),
            fullName = "Client Name",
            phone = "123456789",
            email = "client@example.com",
            userId = userId,
        )
    }
}
