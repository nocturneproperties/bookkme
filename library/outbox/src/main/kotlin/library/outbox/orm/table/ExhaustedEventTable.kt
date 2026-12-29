package library.outbox.orm.table

import com.bookk.core.data.database.BaseUUIDTable
import org.jetbrains.exposed.v1.datetime.timestamp

object ExhaustedEventTable : BaseUUIDTable("exhausted_event") {
    val originalTopic = varchar("original_topic", 255).index()
    val idempotencyKey = varchar("idempotency_key", 255).uniqueIndex()
    val attempt = integer("attempt")
    val payload = blob("payload")
    val delayedAttempts = integer("delayed_attempts").default(0)
    val nextAttemptAt = timestamp("next_attempt_at").nullable()
    val replayRequested = bool("replay_requested").default(false)
    val personalDataEncrypted = bool("personal_data_encrypted").default(false)
    val takenUntil = timestamp("taken_until").nullable()
    val trace = varchar("trace", 255).nullable()
}
