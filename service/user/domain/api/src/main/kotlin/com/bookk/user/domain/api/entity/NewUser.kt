package com.bookk.user.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class NewUser(
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val lastName: String,
    @ProtoNumber(4) val email: String,
    @ProtoNumber(6) val acceptedDocuments: AcceptedLegalDocuments,
    @ProtoNumber(7) val telegramUserId: Long?,
    @ProtoNumber(8) val telegramUsername: String?,
    @ProtoNumber(9) val startsBusiness: Boolean = false,
)
