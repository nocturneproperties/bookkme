package com.bookk.auth.domain.api.authentication.entity

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class Authentication(
    val id: Uuid,
    val userId: Uuid,
    val uuid: Uuid,
    val demoExpiresAt: Instant? = null,
    val recoveryAllowedUntil: Instant? = null,
    val recoveryNotice: RecoveryNotice = RecoveryNotice.NONE,
) {
    val isDemo: Boolean get() = demoExpiresAt != null
    val isRecoveryNoticeDue: Boolean
        get() = recoveryNotice == RecoveryNotice.REQUESTED && recoveryAllowedUntil != null && !isDemo

    fun isRecoveryOpenAt(now: Instant): Boolean {
        val allowedUntil = recoveryAllowedUntil ?: return false
        return !isDemo && now < allowedUntil
    }

    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            userId: Uuid = Uuid.random(),
            uuid: Uuid = Uuid.random(),
            demoExpiresAt: Instant? = null,
            recoveryAllowedUntil: Instant? = null,
            recoveryNotice: RecoveryNotice = RecoveryNotice.NONE,
        ): Authentication {
            return Authentication(id, userId, uuid, demoExpiresAt, recoveryAllowedUntil, recoveryNotice)
        }
    }
}
