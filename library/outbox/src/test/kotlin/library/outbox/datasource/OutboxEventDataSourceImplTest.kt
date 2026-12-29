package library.outbox.datasource

import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import library.outbox.orm.table.OutboxEventTable
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class OutboxEventDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(OutboxEventTable)
        val sut = OutboxEventDataSourceImpl()

        suspend fun enqueue(vararg topics: String) {
            topics.forEach { topic ->
                sut.enqueue(topic = topic, partitionKey = null, payload = byteArrayOf(1), personalDataEncrypted = false)
            }
        }

        suspend fun take(limit: Int = 10, now: Instant = NOW, until: Instant = UNTIL): List<OutboxEvent> {
            return sut.take(limit, now, until)
        }
    }

    @Test
    fun `should return an enqueued event with its topic, partition key and payload`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val payload = byteArrayOf(1, 2, 3)

        whenn()
        suspendTransaction {
            fixture.sut.enqueue(
                topic = "topic.one",
                partitionKey = "key",
                payload = payload,
                personalDataEncrypted = false,
            )
        }
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        val event = pending.single()
        assertEquals("topic.one", event.topic)
        assertEquals("key", event.partitionKey)
        assertArrayEquals(payload, event.payload)
    }

    @Test
    fun `should keep whether an enqueued event's payload is sealed`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        suspendTransaction {
            fixture.sut.enqueue(
                topic = "sealed",
                partitionKey = null,
                payload = byteArrayOf(1),
                personalDataEncrypted = true,
            )
            fixture.sut.enqueue(
                topic = "plain",
                partitionKey = null,
                payload = byteArrayOf(2),
                personalDataEncrypted = false,
            )
        }
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertEquals(
            mapOf("sealed" to true, "plain" to false),
            pending.associate {
                it.topic to it.personalDataEncrypted
            },
        )
    }

    @Test
    fun `should read an event stored before personal data encryption as plaintext`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            OutboxEventTable.insert {
                it[topic] = "topic.one"
                it[payload] = ExposedBlob(byteArrayOf(1))
            }
        }

        whenn()
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertFalse(pending.single().personalDataEncrypted)
    }

    @Test
    fun `should keep an event's trace and read one stored without a trace`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val trace = Trace.start("request:1").next("event:1")

        whenn()
        suspendTransaction {
            fixture.sut.enqueue("traced", null, byteArrayOf(1), personalDataEncrypted = false, trace = trace)
            fixture.sut.enqueue("untraced", null, byteArrayOf(1), personalDataEncrypted = false)
        }
        val pending = suspendTransaction { fixture.take() }

        then()
        assertEquals(listOf(trace, null), pending.map { it.trace })
    }

    @Test
    fun `should tell when the oldest event was stored, taken or not`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction {
            listOf(NOW - 5.minutes, NOW).forEach { storedAt ->
                OutboxEventTable.insert {
                    it[topic] = "topic.first"
                    it[payload] = ExposedBlob(byteArrayOf(1))
                    it[createdAt] = storedAt
                }
            }
            fixture.take()
        }

        whenn()
        val oldest = suspendTransaction { fixture.sut.getOldestCreatedAt() }

        then()
        assertEquals(NOW - 5.minutes, oldest)
    }

    @Test
    fun `should tell no oldest event of an empty outbox`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val oldest = suspendTransaction { fixture.sut.getOldestCreatedAt() }

        then()
        assertNull(oldest)
    }

    @Test
    fun `should keep a missing partition key as null`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        suspendTransaction {
            fixture.sut.enqueue(
                topic = "topic.one",
                partitionKey = null,
                payload = byteArrayOf(1),
                personalDataEncrypted = false,
            )
        }
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertNull(pending.single().partitionKey)
    }

    @Test
    fun `should return pending events in the order they were enqueued`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val topics = listOf("topic.first", "topic.second", "topic.third")

        whenn()
        topics.forEach { topic ->
            suspendTransaction {
                fixture.sut.enqueue(
                    topic = topic,
                    partitionKey = null,
                    payload = byteArrayOf(1),
                    personalDataEncrypted = false,
                )
            }
        }
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertEquals(topics, pending.map { it.topic })
    }

    @Test
    fun `should return at most the requested number of pending events, oldest first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        listOf("topic.first", "topic.second", "topic.third").forEach { topic ->
            suspendTransaction {
                fixture.sut.enqueue(
                    topic = topic,
                    partitionKey = null,
                    payload = byteArrayOf(1),
                    personalDataEncrypted = false,
                )
            }
        }

        whenn()
        val pending = suspendTransaction { fixture.take(limit = 2) }

        then()
        assertEquals(listOf("topic.first", "topic.second"), pending.map { it.topic })
    }

    @Test
    fun `should return no pending events when the outbox is empty`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `should delete only the given events`() = runUnitTest {
        given()
        val fixture = SutFixture()
        listOf("topic.first", "topic.second", "topic.third").forEach { topic ->
            suspendTransaction {
                fixture.sut.enqueue(
                    topic = topic,
                    partitionKey = null,
                    payload = byteArrayOf(1),
                    personalDataEncrypted = false,
                )
            }
        }
        val enqueued = suspendTransaction { fixture.take(limit = 10) }

        whenn()
        suspendTransaction { fixture.sut.delete(enqueued.take(2).map { it.id }) }
        val remaining = suspendTransaction { fixture.take(now = UNTIL + 1.seconds) }

        then()
        assertEquals(listOf("topic.third"), remaining.map { it.topic })
    }

    @Test
    fun `should not enqueue an event when the surrounding transaction rolls back`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        runCatching {
            suspendTransaction {
                fixture.sut.enqueue(
                    topic = "topic.one",
                    partitionKey = null,
                    payload = byteArrayOf(1),
                    personalDataEncrypted = false,
                )
                throw IllegalStateException("business write failed")
            }
        }
        val pending = suspendTransaction { fixture.take(limit = 10) }

        then()
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `should not return an event again before its mark expires`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.enqueue("topic.first", "topic.second") }
        suspendTransaction { fixture.take(limit = 1) }

        whenn()
        val whileMarked = suspendTransaction { fixture.take(now = UNTIL) }
        val afterExpiry = suspendTransaction { fixture.take(limit = 1, now = UNTIL + 1.seconds) }

        then()
        assertEquals(listOf("topic.second"), whileMarked.map { it.topic })
        assertEquals(listOf("topic.first"), afterExpiry.map { it.topic })
    }

    @Test
    fun `should return a released event again at once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.enqueue("topic.first", "topic.second") }
        val taken = suspendTransaction { fixture.take() }

        whenn()
        suspendTransaction { fixture.sut.release(listOf(taken.first().id)) }

        then()
        assertEquals(listOf("topic.first"), suspendTransaction { fixture.take() }.map { it.topic })
    }

    @Test
    fun `should renew only the given marks that expire soon`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.enqueue("topic.renewed", "topic.other") }
        val renewed = suspendTransaction { fixture.take() }.first()

        whenn()
        suspendTransaction {
            fixture.sut.renew(listOf(renewed.id), expiringBefore = UNTIL, until = UNTIL + 9.minutes)
            fixture.sut.renew(listOf(renewed.id), expiringBefore = UNTIL + 1.seconds, until = UNTIL + 5.minutes)
        }

        then()
        val afterOldExpiry = suspendTransaction { fixture.take(now = UNTIL + 1.seconds, until = UNTIL + 9.minutes) }
        val afterNewExpiry = suspendTransaction { fixture.take(now = UNTIL + 6.minutes) }
        assertEquals(listOf("topic.other"), afterOldExpiry.map { it.topic })
        assertEquals(listOf("topic.renewed"), afterNewExpiry.map { it.topic })
    }

    @Test
    fun `should ignore an empty list of ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.enqueue("topic.first") }

        whenn()
        suspendTransaction {
            fixture.sut.renew(emptyList(), expiringBefore = UNTIL, until = UNTIL)
            fixture.sut.release(emptyList())
            fixture.sut.delete(emptyList())
        }

        then()
        assertEquals(1, suspendTransaction { fixture.take() }.size)
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-12-29T12:00:00Z")
        val UNTIL: Instant = NOW + 2.minutes
    }
}
