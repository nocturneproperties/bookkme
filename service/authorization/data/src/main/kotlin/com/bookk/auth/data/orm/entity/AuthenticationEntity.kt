package com.bookk.auth.data.orm.entity

import com.bookk.auth.data.orm.table.AuthenticationTable
import com.bookk.auth.domain.api.authentication.entity.RecoveryNotice
import com.bookk.auth.domain.api.delete_account.entity.DeletionRequest
import com.bookk.core.data.DecoratorUuidEntityClass
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AuthenticationEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var userId by AuthenticationTable.userId
    var uuid by AuthenticationTable.uuid
    var createdAt by AuthenticationTable.createdAt
    var updatedAt by AuthenticationTable.updatedAt
    var demoExpiresAt by AuthenticationTable.demoExpiresAt
    var recoveryAllowedUntil by AuthenticationTable.recoveryAllowedUntil
    var recoveryNotice by AuthenticationTable.recoveryNotice
    var deletionRequest by AuthenticationTable.deletionRequest

    companion object : DecoratorUuidEntityClass<AuthenticationEntity>(AuthenticationTable) {
        fun findByIdAndEndDemo(id: Uuid): AuthenticationEntity? = findByIdAndUpdate(id) {
            it.demoExpiresAt = null
            it.updatedAt = Clock.System.now()
        }

        fun findByIdAndCloseRecovery(id: Uuid): AuthenticationEntity? = findByIdAndUpdate(id) {
            it.recoveryAllowedUntil = null
            it.recoveryNotice = RecoveryNotice.DONE
            it.updatedAt = Clock.System.now()
        }

        fun findByIdAndAnnounceRecovery(
            id: Uuid,
            allowedUntil: Instant,
        ): AuthenticationEntity? = findByIdAndUpdate(id) {
            it.recoveryAllowedUntil = allowedUntil
            it.recoveryNotice = RecoveryNotice.DONE
            it.updatedAt = Clock.System.now()
        }

        fun findByIdAndClearDeletionRequest(id: Uuid): AuthenticationEntity? = findByIdAndUpdate(id) {
            it.deletionRequest = DeletionRequest.NONE
            it.updatedAt = Clock.System.now()
        }
    }
}
