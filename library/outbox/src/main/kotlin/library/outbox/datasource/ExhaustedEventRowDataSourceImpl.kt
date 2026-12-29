package library.outbox.datasource

import com.bookk.core.data.DataSource
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.map.toDomain
import com.bookk.core.domain.entity.Error
import com.bookk.core.trace.Trace
import library.outbox.orm.entity.ExhaustedEventEntity
import library.outbox.orm.table.ExhaustedEventTable
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.count
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ExhaustedEventRowDataSourceImpl : DataSource(), ExhaustedEventRowDataSource {

    override suspend fun save(
        dltEvent: DltEvent,
        personalDataEncrypted: Boolean,
        nextAttemptAt: Instant?,
        trace: Trace?,
    ) {
        dbQuery {
            runCatching {
                ExhaustedEventTable.insertAndGetId {
                    it[originalTopic] = dltEvent.originalTopic
                    it[idempotencyKey] = dltEvent.idempotencyKey
                    it[attempt] = dltEvent.attempt
                    it[delayedAttempts] = dltEvent.delayedAttempts
                    it[ExhaustedEventTable.nextAttemptAt] = nextAttemptAt
                    it[payload] = ExposedBlob(dltEvent.payload)
                    it[ExhaustedEventTable.personalDataEncrypted] = personalDataEncrypted
                    it[ExhaustedEventTable.trace] = trace?.toString()
                }
            }.onFailure { failure -> if (failure.toDomain() !is Error.UniqueConstraintFailed) throw failure }
        }
    }

    override suspend fun findByOriginalTopic(originalTopic: String): List<DltEvent> = dbQuery {
        ExhaustedEventEntity.find { ExhaustedEventTable.originalTopic eq originalTopic }
            .map { it.domain() }
    }

    override suspend fun requestReplayOfGivenUp() {
        dbQuery { ExhaustedEventTable.update({ isGivenUp() }) { it[replayRequested] = true } }
    }

    override suspend fun takeDue(now: Instant, until: Instant, limit: Int): List<ExhaustedEventRow> = dbQuery {
        val rows = ExhaustedEventEntity.find { isDue(now) and isFree(now) }
            .orderBy(ExhaustedEventTable.createdAt to SortOrder.ASC, ExhaustedEventTable.id to SortOrder.ASC)
            .limit(limit)
            .forUpdate()
            .map { it.row() }
        if (rows.isEmpty()) return@dbQuery rows

        ExhaustedEventTable.update({ ExhaustedEventTable.id inList rows.map { it.id } }) { it[takenUntil] = until }
        rows
    }

    override suspend fun renew(ids: List<Uuid>, expiringBefore: Instant, until: Instant) {
        if (ids.isEmpty()) return
        dbQuery {
            ExhaustedEventTable.update(
                { (ExhaustedEventTable.id inList ids) and (ExhaustedEventTable.takenUntil less expiringBefore) },
            ) { it[takenUntil] = until }
        }
    }

    override suspend fun release(ids: List<Uuid>) {
        if (ids.isEmpty()) return
        dbQuery { ExhaustedEventTable.update({ ExhaustedEventTable.id inList ids }) { it[takenUntil] = null } }
    }

    override suspend fun delete(ids: List<Uuid>) {
        if (ids.isEmpty()) return
        dbQuery { ExhaustedEventTable.deleteWhere { ExhaustedEventTable.id inList ids } }
    }

    override suspend fun giveUp(ids: List<Uuid>) {
        if (ids.isEmpty()) return
        dbQuery {
            ExhaustedEventTable.update({ ExhaustedEventTable.id inList ids }) {
                it[replayRequested] = false
                it[nextAttemptAt] = null
                it[takenUntil] = null
            }
        }
    }

    override suspend fun countGivenUpByOriginalTopic(): Map<String, Long> = dbQuery {
        val parked = ExhaustedEventTable.id.count()
        ExhaustedEventTable.select(ExhaustedEventTable.originalTopic, parked)
            .where { isGivenUp() }
            .groupBy(ExhaustedEventTable.originalTopic)
            .associate { it[ExhaustedEventTable.originalTopic] to it[parked] }
    }

    override suspend fun deleteParkedBefore(cutoff: Instant): Int = dbQuery {
        ExhaustedEventTable.deleteWhere { ExhaustedEventTable.createdAt less cutoff }
    }

    private fun isDue(now: Instant): Op<Boolean> {
        return (ExhaustedEventTable.replayRequested eq true) or (ExhaustedEventTable.nextAttemptAt lessEq now)
    }

    private fun isFree(now: Instant): Op<Boolean> {
        return ExhaustedEventTable.takenUntil.isNull() or (ExhaustedEventTable.takenUntil less now)
    }

    private fun isGivenUp(): Op<Boolean> {
        return ExhaustedEventTable.nextAttemptAt.isNull()
    }
}
