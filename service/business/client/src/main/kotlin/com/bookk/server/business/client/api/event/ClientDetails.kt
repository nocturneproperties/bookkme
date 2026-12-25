package com.bookk.server.business.client.api.event

import com.bookk.business.domain.api.client.entity.Client
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class ClientDetails(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val lastName: String,
    @ProtoNumber(3) val phone: String?,
    @ProtoNumber(4) val email: String?,
    @ProtoNumber(5) val updatedAt: Instant,
) {
    companion object {
        fun of(client: Client): ClientDetails {
            return ClientDetails(
                client.name,
                client.lastName,
                client.phone,
                client.email,
                client.requireDetailsUpdatedAt(),
            )
        }

        fun stub(
            name: String = "Olena",
            lastName: String = "Kovalenko",
            phone: String? = "+380501234567",
            email: String? = "olena@example.com",
            updatedAt: Instant = Instant.fromEpochMilliseconds(0),
        ): ClientDetails {
            return ClientDetails(name, lastName, phone, email, updatedAt)
        }
    }
}
