package com.bookk.business.microservice.route.api.model

import com.bookk.business.domain.api.client.entity.Client
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
internal class ClientImportEntry(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val lastName: String,
    @ProtoNumber(3) val phone: String?,
    @ProtoNumber(4) val email: String?,
    @ProtoNumber(5) val description: String?,
    @ProtoNumber(6) val telegramUsername: String?,
) {
    fun toDetachedClient(): Client.Detached {
        return Client.Detached(
            id = Uuid.random(),
            name = name,
            lastName = lastName,
            phone = phone,
            email = email,
            description = description,
            telegramUsername = telegramUsername,
        )
    }
}
