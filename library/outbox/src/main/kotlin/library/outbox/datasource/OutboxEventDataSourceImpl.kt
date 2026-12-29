package library.outbox.datasource

import com.bookk.core.data.DataSource
import com.bookk.core.trace.Trace
import library.outbox.orm.table.OutboxEventTable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Instant

class OutboxEventDataSourceImpl : DataSource(), OutboxEventDataSource {

    override suspend fun enqueue(
        topic: String,
        partitionKey: String?,
        payload: ByteArray,
        personalDataEncrypted: Boolean,
        trace: Trace?,
    ) {
        dbQuery {
            OutboxEventTable.insert {
                it[OutboxEventTable.topic] = topic
                it[OutboxEventTable.partitionKey] = partitionKey
                it[OutboxEventTable.payload] = ExposedBlob(payload)
                it[OutboxEventTable.personalDataEncrypted] = personalDataEncrypted
                it[OutboxEventTable.trace] = trace?.toString()
            }
        }
    }

    override suspend fun take(limit: Int, now: Instant, until: Instant): List<OutboxEvent> = dbQuery {
        val events = OutboxEventTable.selectAll()
            .where { OutboxEventTable.takenUntil.isNull() or (OutboxEventTable.takenUntil less now) }
            .orderBy(OutboxEventTable.id, SortOrder.ASC)
            .limit(limit)
            .forUpdate()
            .map { it.toOutboxEvent() }
        if (events.isEmpty()) return@dbQuery events

        OutboxEventTable.update({ OutboxEventTable.id inList events.map { it.id } }) { it[takenUntil] = until }
        events
    }

    override suspend fun renew(ids: List<Long>, expiringBefore: Instant, until: Instant) {
        if (ids.isEmpty()) return
        dbQuery {
            OutboxEventTable.update(
                { (OutboxEventTable.id inList ids) and (OutboxEventTable.takenUntil less expiringBefore) },
            ) { it[takenUntil] = until }
        }
    }

    override suspend fun release(ids: List<Long>) {
        if (ids.isEmpty()) return
        dbQuery { OutboxEventTable.update({ OutboxEventTable.id inList ids }) { it[takenUntil] = null } }
    }

    override suspend fun delete(ids: List<Long>) {
        if (ids.isEmpty()) return
        dbQuery { OutboxEventTable.deleteWhere { OutboxEventTable.id inList ids } }
    }

    override suspend fun getOldestCreatedAt(): Instant? = dbQuery {
        OutboxEventTable
            .select(OutboxEventTable.createdAt)
            .orderBy(OutboxEventTable.id, SortOrder.ASC)
            .limit(1)
            .firstOrNull()
            ?.get(OutboxEventTable.createdAt)
    }

    private fun ResultRow.toOutboxEvent() = OutboxEvent(
        id = this[OutboxEventTable.id].value,
        topic = this[OutboxEventTable.topic],
        partitionKey = this[OutboxEventTable.partitionKey],
        payload = this[OutboxEventTable.payload].bytes,
        personalDataEncrypted = this[OutboxEventTable.personalDataEncrypted],
        trace = Trace.parse(this[OutboxEventTable.trace]),
    )
}
