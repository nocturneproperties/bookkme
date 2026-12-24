package com.bookk.auth.data.datasource

import com.bookk.auth.data.map.toDomain
import com.bookk.auth.data.orm.entity.AuthenticationEntity
import com.bookk.auth.data.orm.table.AuthenticationTable
import com.bookk.auth.domain.api.authentication.entity.AccountActivity
import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.authentication.entity.DemoAccount
import com.bookk.auth.domain.api.authentication.entity.DormancyStage
import com.bookk.auth.domain.api.authentication.entity.DormantAccount
import com.bookk.auth.domain.api.authentication.entity.LockedAccount
import com.bookk.auth.domain.api.authentication.entity.RecoveryNotice
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AccountDataSourceImpl : DataSource(), AccountDataSource {

    override suspend fun createAuthorization(info: Authentication): Authentication = dbQuery {
        AuthenticationTable.insertAndGetId {
            it[userId] = info.userId
            it[uuid] = info.uuid
            it[demoExpiresAt] = info.demoExpiresAt
            it[updatedAt] = Clock.System.now()
        }.let {
            info.copy(id = it.value)
        }
    }

    override suspend fun getAuthRecordById(id: Uuid): Authentication? = dbQuery {
        AuthenticationTable.selectAll()
            .where { AuthenticationTable.id eq id }
            .map { AuthenticationEntity.wrapRow(it).toDomain() }
            .singleOrNull()
    }

    override suspend fun getAuthRecordByIdForUpdate(id: Uuid): Authentication? = dbQuery {
        AuthenticationEntity.find { AuthenticationTable.id eq id }
            .forUpdate()
            .singleOrNull()
            ?.toDomain()
    }

    override suspend fun lockAccount(id: Uuid): Boolean = dbQuery {
        AuthenticationTable.select(AuthenticationTable.id)
            .where { AuthenticationTable.id eq id }
            .forUpdate()
            .any()
    }

    override suspend fun lockAccountOfUser(userId: Uuid): LockedAccount? = dbQuery {
        AuthenticationTable.select(AuthenticationTable.id, AuthenticationTable.deletionHold)
            .where { AuthenticationTable.userId eq userId }
            .forUpdate()
            .singleOrNull()
            ?.let { LockedAccount(it[AuthenticationTable.id].value, it[AuthenticationTable.deletionHold]) }
    }

    override suspend fun getAuthRecordByUUID(uuid: Uuid): Authentication? = dbQuery {
        AuthenticationTable.selectAll()
            .where { AuthenticationTable.uuid eq uuid }
            .map { AuthenticationEntity.wrapRow(it).toDomain() }
            .singleOrNull()
    }

    override suspend fun getAuthRecordByUserId(userId: Uuid): Authentication? = dbQuery {
        AuthenticationTable.selectAll()
            .where { AuthenticationTable.userId eq userId }
            .map { AuthenticationEntity.wrapRow(it).toDomain() }
            .singleOrNull()
    }

    override suspend fun getAccountActivity(userId: Uuid): AccountActivity? = dbQuery {
        AuthenticationTable.select(
            AuthenticationTable.id,
            AuthenticationTable.createdAt,
            AuthenticationTable.lastActiveAt,
        )
            .where { AuthenticationTable.userId eq userId }
            .singleOrNull()
            ?.let {
                AccountActivity(
                    it[AuthenticationTable.id].value,
                    it[AuthenticationTable.createdAt],
                    it[AuthenticationTable.lastActiveAt],
                )
            }
    }

    override suspend fun deleteAuthorization(authId: Uuid) = dbQuery<Unit> {
        AuthenticationTable.deleteWhere {
            AuthenticationTable.id eq authId
        }
    }

    override suspend fun recordActivity(authId: Uuid, at: Instant, unlessRecordedSince: Instant) = dbQuery<Unit> {
        val staleOrDormant = (AuthenticationTable.lastActiveAt less unlessRecordedSince) or
            (AuthenticationTable.dormancyStage neq DormancyStage.ACTIVE)
        AuthenticationTable.update(where = { (AuthenticationTable.id eq authId) and staleOrDormant }) {
            it[lastActiveAt] = at
            it[dormancyStage] = DormancyStage.ACTIVE
            it[dormancyWarnedAt] = null
        }
    }

    override suspend fun getDormantAccounts(inactiveSince: Instant): List<DormantAccount> = dbQuery {
        AuthenticationTable.selectAll()
            .where {
                (AuthenticationTable.lastActiveAt less inactiveSince) and
                    (AuthenticationTable.deletionHold eq false)
            }
            .map { it.toDormantAccount() }
    }

    override suspend fun getDormantAccountForUpdate(userId: Uuid): DormantAccount? = dbQuery {
        AuthenticationTable.selectAll()
            .where { AuthenticationTable.userId eq userId }
            .forUpdate()
            .singleOrNull()
            ?.toDormantAccount()
    }

    override suspend fun setDormancyStage(userId: Uuid, stage: DormancyStage, warnedAt: Instant?) = dbQuery<Unit> {
        AuthenticationTable.update(where = { AuthenticationTable.userId eq userId }) {
            it[dormancyStage] = stage
            it[dormancyWarnedAt] = warnedAt
        }
    }

    override suspend fun getLastActiveAt(userIds: Collection<Uuid>): Map<Uuid, Instant> = dbQuery {
        if (userIds.isEmpty()) return@dbQuery emptyMap()
        AuthenticationTable.select(AuthenticationTable.userId, AuthenticationTable.lastActiveAt)
            .where { AuthenticationTable.userId inList userIds }
            .associate { it[AuthenticationTable.userId] to it[AuthenticationTable.lastActiveAt] }
    }

    override suspend fun countDemoAccountsActiveAt(now: Instant): Long = dbQuery {
        AuthenticationTable.selectAll()
            .where { AuthenticationTable.demoExpiresAt greater now }
            .count()
    }

    override suspend fun getDemoAccountsExpiredBefore(before: Instant): List<DemoAccount> = dbQuery {
        AuthenticationTable.select(demoAccountColumns)
            .where { AuthenticationTable.demoExpiresAt less before }
            .map { it.toDemoAccount() }
    }

    override suspend fun getDemoAccountForUpdate(authId: Uuid): DemoAccount? = dbQuery {
        AuthenticationTable.select(demoAccountColumns)
            .where { (AuthenticationTable.id eq authId) and AuthenticationTable.demoExpiresAt.isNotNull() }
            .forUpdate()
            .singleOrNull()
            ?.toDemoAccount()
    }

    override suspend fun endDemo(authId: Uuid) = dbQuery<Unit> {
        AuthenticationEntity.findByIdAndEndDemo(authId)
    }

    override suspend fun closeRecovery(authId: Uuid) = dbQuery<Unit> {
        AuthenticationEntity.findByIdAndCloseRecovery(authId)
    }

    override suspend fun getRequestedRecoveryNotices(limit: Int): List<Uuid> = dbQuery {
        AuthenticationTable.select(AuthenticationTable.id)
            .where {
                (AuthenticationTable.recoveryNotice eq RecoveryNotice.REQUESTED) and
                    AuthenticationTable.recoveryAllowedUntil.isNotNull()
            }
            .limit(limit)
            .map { it[AuthenticationTable.id].value }
    }

    override suspend fun announceRecovery(authId: Uuid, allowedUntil: Instant) = dbQuery<Unit> {
        AuthenticationEntity.findByIdAndAnnounceRecovery(authId, allowedUntil)
    }

    private val demoAccountColumns = listOf(
        AuthenticationTable.id,
        AuthenticationTable.userId,
        AuthenticationTable.demoExpiresAt,
        AuthenticationTable.deletionHold,
    )

    private fun ResultRow.toDemoAccount(): DemoAccount {
        return DemoAccount(
            authId = this[AuthenticationTable.id].value,
            userId = this[AuthenticationTable.userId],
            expiresAt = requireNotNull(this[AuthenticationTable.demoExpiresAt]),
            deletionHold = this[AuthenticationTable.deletionHold],
        )
    }

    private fun ResultRow.toDormantAccount() = DormantAccount(
        authId = this[AuthenticationTable.id].value,
        userId = this[AuthenticationTable.userId],
        lastActiveAt = this[AuthenticationTable.lastActiveAt],
        stage = this[AuthenticationTable.dormancyStage],
        warnedAt = this[AuthenticationTable.dormancyWarnedAt],
        deletionHold = this[AuthenticationTable.deletionHold],
    )
}
