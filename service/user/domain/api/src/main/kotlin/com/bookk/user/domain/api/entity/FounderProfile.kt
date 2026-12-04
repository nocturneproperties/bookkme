package com.bookk.user.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class FounderProfile(
    @ProtoNumber(1) val user: User,
    @ProtoNumber(2) val legalDocumentsAccepted: Boolean,
) {
    companion object {
        fun stub(user: User = User.stub(), legalDocumentsAccepted: Boolean = true): FounderProfile {
            return FounderProfile(user, legalDocumentsAccepted)
        }
    }
}
