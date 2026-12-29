package library.outbox.orm.entity

import com.bookk.core.data.DecoratorUuidEntityClass
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.trace.Trace
import library.outbox.datasource.ExhaustedEventRow
import library.outbox.orm.table.ExhaustedEventTable
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.uuid.Uuid

internal class ExhaustedEventEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var originalTopic by ExhaustedEventTable.originalTopic
    var idempotencyKey by ExhaustedEventTable.idempotencyKey
    var attempt by ExhaustedEventTable.attempt
    var delayedAttempts by ExhaustedEventTable.delayedAttempts
    var payload by ExhaustedEventTable.payload
    val createdAt by ExhaustedEventTable.createdAt
    var personalDataEncrypted by ExhaustedEventTable.personalDataEncrypted
    var trace by ExhaustedEventTable.trace

    fun domain(): DltEvent = DltEvent(
        payload = payload.bytes,
        originalTopic = originalTopic,
        attempt = attempt,
        topic = originalTopic,
        idempotencyKey = idempotencyKey,
        dataSubject = null,
        delayedAttempts = delayedAttempts,
        occurredAt = createdAt,
    )

    fun row(): ExhaustedEventRow {
        return ExhaustedEventRow(
            id = id.value,
            event = domain(),
            personalDataEncrypted = personalDataEncrypted,
            trace = Trace.parse(trace),
        )
    }

    companion object : DecoratorUuidEntityClass<ExhaustedEventEntity>(ExhaustedEventTable)
}
