package com.bookk.auth.domain.api.recovery.entity

import com.bookk.auth.domain.api.authentication.entity.Authentication
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class AccountRecoveryAttempt(
    @ProtoNumber(1) val authId: Uuid,
    @ProtoNumber(2) val allowedUntil: Instant,
) {
    fun isStillOpenFor(account: Authentication, now: Instant): Boolean {
        return account.isRecoveryOpenAt(now) && account.recoveryAllowedUntil == allowedUntil
    }

    companion object {
        fun stub(
            authId: Uuid = Uuid.random(),
            allowedUntil: Instant = Instant.fromEpochMilliseconds(0),
        ): AccountRecoveryAttempt {
            return AccountRecoveryAttempt(authId, allowedUntil)
        }
    }
}
