package com.bookk.server.auth.client.deletion

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant

@Serializable
data class AccountDeletionStatus(
    @ProtoNumber(1) val deletesAt: Instant?,
) {
    companion object {
        fun stub(deletesAt: Instant? = null): AccountDeletionStatus {
            return AccountDeletionStatus(deletesAt)
        }
    }
}
