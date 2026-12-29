package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class DataSubjectIdsTest {

    @Serializable
    private class DltEventBeforeDataSubject(
        @ProtoNumber(1) val payload: ByteArray,
        @ProtoNumber(2) val originalTopic: String,
        @ProtoNumber(3) val attempt: Int,
        @ProtoNumber(4) val topic: String,
        @ProtoNumber(5) val idempotencyKey: String,
    )

    private class SutFixture {
        val protoBuf = ProtoBuf { encodeDefaults = true }

        fun overTheWire(ids: DataSubjectIds): DataSubjectIds {
            val encoded = protoBuf.encodeToByteArray(DataSubjectIds.serializer(), ids)
            return protoBuf.decodeFromByteArray(DataSubjectIds.serializer(), encoded)
        }
    }

    @Test
    fun `should give back every kind of data subject after serialization`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subjects = listOf(
            DataSubject.User(Uuid.random()),
            DataSubject.Client(clientId = Uuid.random(), userId = Uuid.random()),
            DataSubject.Client(clientId = Uuid.random(), userId = null),
        )

        whenn()
        val restored = subjects.map { fixture.overTheWire(DataSubjectIds.of(it)).toDataSubject() }

        then()
        assertEquals(subjects, restored)
    }

    @Test
    fun `should read a dlt event sent before it named its data subject`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val old = DltEventBeforeDataSubject(byteArrayOf(1, 2), "topic", 1, "topic_dlt", "key")
        val encoded = fixture.protoBuf.encodeToByteArray(DltEventBeforeDataSubject.serializer(), old)

        whenn()
        val decoded = fixture.protoBuf.decodeFromByteArray(DltEvent.serializer(), encoded)

        then()
        assertNull(decoded.dataSubject)
        assertArrayEquals(old.payload, decoded.payload)
        assertEquals(old.idempotencyKey, decoded.idempotencyKey)
    }

    @Test
    fun `should let an older instance read a dlt event naming its data subject`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sent = DltEvent.stub(
            payload = byteArrayOf(1, 2),
            dataSubject = DataSubjectIds.of(DataSubject.User(Uuid.random())),
        )
        val encoded = fixture.protoBuf.encodeToByteArray(DltEvent.serializer(), sent)

        whenn()
        val decoded = fixture.protoBuf.decodeFromByteArray(DltEventBeforeDataSubject.serializer(), encoded)

        then()
        assertArrayEquals(sent.payload, decoded.payload)
        assertEquals(sent.idempotencyKey, decoded.idempotencyKey)
    }
}
