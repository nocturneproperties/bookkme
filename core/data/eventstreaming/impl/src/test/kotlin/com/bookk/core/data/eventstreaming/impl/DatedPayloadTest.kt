package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.impl.kafka.KeyedTestEvent
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class DatedPayloadTest {

    @Serializable
    private data class TimelessEvent(@ProtoNumber(1) val name: String)

    private class SutFixture {
        val protoBuf = ProtoBuf { encodeDefaults = true }

        fun datedPersonalEvent(payload: ByteArray): PersonalTestEvent {
            val dated = protoBuf.datedPayload(PersonalTestEvent.serializer().descriptor, payload, PARKED_AT)
            return protoBuf.decodeFromByteArray(PersonalTestEvent.serializer(), dated)
        }
    }

    @Test
    fun `should date an event stored without a time by when it was parked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val undated = UndatedTestEvent(userId = Uuid.random(), name = "Alice", topic = "topic", idempotencyKey = "key")

        whenn()
        val event = fixture.datedPersonalEvent(
            fixture.protoBuf.encodeToByteArray(UndatedTestEvent.serializer(), undated),
        )

        then()
        assertEquals(PersonalTestEvent(undated.userId, "Alice", "topic", "key", PARKED_AT), event)
    }

    @Test
    fun `should keep the time an event was stored with`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val stored = PersonalTestEvent(Uuid.random(), "Alice", "topic", occurredAt = PARKED_AT + 1.minutes)

        whenn()
        val event = fixture.datedPersonalEvent(
            fixture.protoBuf.encodeToByteArray(PersonalTestEvent.serializer(), stored),
        )

        then()
        assertEquals(stored, event)
    }

    @Test
    fun `should date an event whose fields are numbered by their order`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val dated = fixture.protoBuf.datedPayload(KeyedTestEvent.serializer().descriptor, byteArrayOf(), PARKED_AT)

        then()
        val time = fixture.protoBuf.decodeFromByteArray(FifthFieldTime.serializer(), dated)
        assertEquals(PARKED_AT, time.occurredAt)
    }

    @Test
    fun `should leave an event that serializes no time as it was stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val payload = fixture.protoBuf.encodeToByteArray(TimelessEvent.serializer(), TimelessEvent("Alice"))

        whenn()
        val dated = fixture.protoBuf.datedPayload(TimelessEvent.serializer().descriptor, payload, PARKED_AT)

        then()
        assertArrayEquals(payload, dated)
    }

    @Serializable
    private data class FifthFieldTime(@ProtoNumber(5) val occurredAt: Instant)

    private companion object {
        val PARKED_AT: Instant = Instant.parse("2026-12-01T10:00:00.123456Z")
    }
}
