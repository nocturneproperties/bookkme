package library.outbox.datasource

import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import library.outbox.orm.table.ExhaustedEventTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ExhaustedEventRowDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(ExhaustedEventTable)
        val sut = ExhaustedEventRowDataSourceImpl()

        suspend fun findWithoutTime(originalTopic: String): List<DltEvent> {
            return suspendTransaction { sut.findByOriginalTopic(originalTopic) }.map { it.withoutTime() }
        }
    }

    private fun dltEvent(originalTopic: String = "topic.one", attempt: Int = 3) = DltEvent(
        payload = "payload".toByteArray(),
        originalTopic = originalTopic,
        attempt = attempt,
        topic = originalTopic,
        idempotencyKey = Uuid.random().toString(),
        dataSubject = null,
        occurredAt = Instant.DISTANT_PAST,
    )

    @Test
    fun `should save and find an exhausted event by original topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = dltEvent()

        whenn()
        suspendTransaction { fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null) }
        val found = suspendTransaction { fixture.sut.findByOriginalTopic(event.originalTopic) }

        then()
        assertEquals(1, found.size)
        assertEquals(event, found.single().withoutTime())
    }

    @Test
    fun `should return empty list for a topic with no exhausted events`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val found = suspendTransaction { fixture.sut.findByOriginalTopic("topic.unknown") }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should not find events saved under a different original topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            fixture.sut.save(
                dltEvent(originalTopic = "topic.other"),
                personalDataEncrypted = false,
                nextAttemptAt = null,
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.findByOriginalTopic("topic.one") }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should treat saving the same idempotency key twice as already persisted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = dltEvent()
        suspendTransaction { fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null) }

        whenn()
        suspendTransaction { fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null) }
        val found = suspendTransaction { fixture.sut.findByOriginalTopic(event.originalTopic) }

        then()
        assertEquals(1, found.size)
    }

    @Test
    fun `should not request a replay of a newly parked event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = null) }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertTrue(locked.isEmpty())
    }

    @Test
    fun `should request a replay of every parked event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = dltEvent(originalTopic = "topic.one")
        val second = dltEvent(originalTopic = "topic.two")
        suspendTransaction {
            fixture.sut.save(first, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.save(second, personalDataEncrypted = false, nextAttemptAt = null)
        }

        whenn()
        suspendTransaction { fixture.sut.requestReplayOfGivenUp() }
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertEquals(setOf(first, second), locked.map { it.event.withoutTime() }.toSet())
    }

    @Test
    fun `should lock an event once its next attempt is due and not before`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val due = dltEvent().copy(delayedAttempts = 2)
        suspendTransaction {
            fixture.sut.save(due, personalDataEncrypted = false, nextAttemptAt = NOW)
            fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW + 1.seconds)
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertEquals(listOf(due), locked.map { it.event.withoutTime() })
    }

    @Test
    fun `should leave an event waiting for its next attempt out of a replay of given up events`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val givenUp = dltEvent()
        suspendTransaction {
            fixture.sut.save(givenUp, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW + 1.minutes)
        }

        whenn()
        suspendTransaction { fixture.sut.requestReplayOfGivenUp() }
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertEquals(listOf(givenUp), locked.map { it.event.withoutTime() })
    }

    @Test
    fun `should count an event only once it was given up`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW) }
        val id = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }.singleOrNull()?.id

        whenn()
        val countWhileWaiting = suspendTransaction { fixture.sut.countGivenUpByOriginalTopic() }
        suspendTransaction { fixture.sut.giveUp(listOfNotNull(id)) }
        val countOnceGivenUp = suspendTransaction { fixture.sut.countGivenUpByOriginalTopic() }

        then()
        assertTrue(countWhileWaiting.isEmpty())
        assertEquals(mapOf("topic.one" to 1L), countOnceGivenUp)
        assertTrue(suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }.isEmpty())
    }

    @Test
    fun `should keep a parked event's trace and read one parked without a trace`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val trace = Trace.start("request:1").next("event:1")
        suspendTransaction {
            fixture.sut.save(dltEvent("traced"), personalDataEncrypted = false, nextAttemptAt = NOW, trace = trace)
            fixture.sut.save(dltEvent("untraced"), personalDataEncrypted = false, nextAttemptAt = NOW)
        }

        whenn()
        val due = suspendTransaction { fixture.sut.takeDue(NOW, NOW + 1.minutes, limit = 10) }

        then()
        assertEquals(mapOf("traced" to trace, "untraced" to null), due.associate { it.event.originalTopic to it.trace })
    }

    @Test
    fun `should keep whether a parked event's payload is sealed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            fixture.sut.save(dltEvent(originalTopic = "sealed"), personalDataEncrypted = true, nextAttemptAt = null)
            fixture.sut.save(dltEvent(originalTopic = "plain"), personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.requestReplayOfGivenUp()
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertEquals(
            mapOf("sealed" to true, "plain" to false),
            locked.associate { it.event.originalTopic to it.personalDataEncrypted },
        )
    }

    @Test
    fun `should read an event parked before personal data encryption as plaintext`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            ExhaustedEventTable.insert {
                it[originalTopic] = "topic.one"
                it[idempotencyKey] = Uuid.random().toString()
                it[attempt] = 3
                it[payload] = ExposedBlob("payload".toByteArray())
                it[replayRequested] = true
            }
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertFalse(locked.single().personalDataEncrypted)
    }

    @Test
    fun `should lock no more requested events than the limit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            repeat(3) { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = null) }
            fixture.sut.requestReplayOfGivenUp()
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 2) }

        then()
        assertEquals(2, locked.size)
    }

    @Test
    fun `should not request a replay of an event parked after the request`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val requested = dltEvent()
        suspendTransaction {
            fixture.sut.save(requested, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.requestReplayOfGivenUp()
            fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = null)
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        then()
        assertEquals(listOf(requested), locked.map { it.event.withoutTime() })
    }

    @Test
    fun `should delete only the given exhausted events`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val deleted = dltEvent()
        val kept = dltEvent()
        suspendTransaction {
            fixture.sut.save(deleted, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.save(kept, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.requestReplayOfGivenUp()
        }
        val deletedId = suspendTransaction {
            fixture.sut.takeDue(NOW, until = UNTIL, limit = 10)
        }.single { it.event.withoutTime() == deleted }.id

        whenn()
        suspendTransaction { fixture.sut.delete(listOf(deletedId)) }

        then()
        assertEquals(listOf(kept), fixture.findWithoutTime(kept.originalTopic))
    }

    @Test
    fun `should keep an event whose replay request is cleared without requesting it again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = dltEvent()
        suspendTransaction {
            fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.requestReplayOfGivenUp()
        }
        val id = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }.single().id

        whenn()
        suspendTransaction { fixture.sut.giveUp(listOf(id)) }

        then()
        assertTrue(suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }.isEmpty())
        assertEquals(listOf(event), fixture.findWithoutTime(event.originalTopic))
    }

    @Test
    fun `should ignore an empty list of ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = dltEvent()
        suspendTransaction { fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null) }

        whenn()
        suspendTransaction {
            fixture.sut.delete(emptyList())
            fixture.sut.giveUp(emptyList())
            fixture.sut.renew(emptyList(), expiringBefore = UNTIL, until = UNTIL)
            fixture.sut.release(emptyList())
        }

        then()
        assertEquals(listOf(event), fixture.findWithoutTime(event.originalTopic))
    }

    @Test
    fun `should count parked events per original topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            repeat(2) {
                fixture.sut.save(
                    dltEvent(originalTopic = "topic.one"),
                    personalDataEncrypted = false,
                    nextAttemptAt = null,
                )
            }
            fixture.sut.save(dltEvent(originalTopic = "topic.two"), personalDataEncrypted = false, nextAttemptAt = null)
        }

        whenn()
        val counts = suspendTransaction { fixture.sut.countGivenUpByOriginalTopic() }

        then()
        assertEquals(mapOf("topic.one" to 2L, "topic.two" to 1L), counts)
    }

    @Test
    fun `should count nothing when no event is parked`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val counts = suspendTransaction { fixture.sut.countGivenUpByOriginalTopic() }

        then()
        assertTrue(counts.isEmpty())
    }

    @Test
    fun `should delete only the events parked before the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val expired = dltEvent(originalTopic = "topic.expired")
        val recent = dltEvent(originalTopic = "topic.recent")
        suspendTransaction {
            fixture.sut.save(expired, personalDataEncrypted = false, nextAttemptAt = null)
            fixture.sut.save(recent, personalDataEncrypted = false, nextAttemptAt = null)
            ExhaustedEventTable.update(where = { ExhaustedEventTable.originalTopic eq expired.originalTopic }) {
                it[createdAt] = Instant.fromEpochMilliseconds(0)
            }
        }

        whenn()
        val deleted = suspendTransaction { fixture.sut.deleteParkedBefore(Clock.System.now() - 30.days) }

        then()
        assertEquals(1, deleted)
        assertTrue(suspendTransaction { fixture.sut.findByOriginalTopic(expired.originalTopic) }.isEmpty())
        assertEquals(listOf(recent), fixture.findWithoutTime(recent.originalTopic))
    }

    @Test
    fun `should not return a due event again before its mark expires`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW) }
        suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        whenn()
        val whileMarked = suspendTransaction { fixture.sut.takeDue(UNTIL, until = UNTIL, limit = 10) }
        val afterExpiry = suspendTransaction { fixture.sut.takeDue(UNTIL + 1.seconds, until = UNTIL, limit = 10) }

        then()
        assertTrue(whileMarked.isEmpty())
        assertEquals(1, afterExpiry.size)
    }

    @Test
    fun `should return a released event again and keep it due`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW) }
        val taken = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        whenn()
        suspendTransaction { fixture.sut.release(taken.map { it.id }) }

        then()
        val again = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }
        assertEquals(taken.map { it.id }, again.map { it.id })
    }

    @Test
    fun `should renew a mark that expires soon`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.save(dltEvent(), personalDataEncrypted = false, nextAttemptAt = NOW) }
        val taken = suspendTransaction { fixture.sut.takeDue(NOW, until = UNTIL, limit = 10) }

        whenn()
        suspendTransaction {
            fixture.sut.renew(taken.map { it.id }, expiringBefore = UNTIL + 1.seconds, until = UNTIL + 5.minutes)
        }

        then()
        val afterOldExpiry = suspendTransaction { fixture.sut.takeDue(UNTIL + 1.minutes, until = UNTIL, limit = 10) }
        assertTrue(afterOldExpiry.isEmpty())
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-29T12:00:00Z")
        val UNTIL: Instant = NOW + 2.minutes
    }

    @Test
    fun `should date an event read back by the time it was parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val parkedAt = Instant.fromEpochSeconds(1_000)
        val event = dltEvent()
        suspendTransaction {
            fixture.sut.save(event, personalDataEncrypted = false, nextAttemptAt = null)
            ExhaustedEventTable.update { it[createdAt] = parkedAt }
        }

        whenn()
        val found = suspendTransaction { fixture.sut.findByOriginalTopic(event.originalTopic) }

        then()
        assertEquals(parkedAt, found.single().occurredAt)
    }
}

private fun DltEvent.withoutTime(): DltEvent {
    return copy(occurredAt = Instant.DISTANT_PAST)
}
