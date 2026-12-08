package com.bookk.server.business.client.api

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import library.schedule.Schedule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

@Serializable
private data class PinnedBusinessBeforeOwner(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val address: String,
    @ProtoNumber(4) val timeZone: TimeZone,
    @ProtoNumber(5) val schedule: Schedule,
)

@Serializable
private data class PinnedBusinessBeforeDemo(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val address: String,
    @ProtoNumber(4) val timeZone: TimeZone,
    @ProtoNumber(5) val schedule: Schedule,
    @ProtoNumber(6) val ownerUserId: Uuid,
)

@Serializable
private data class PinnedBusinessBeforeCurrency(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val address: String,
    @ProtoNumber(4) val timeZone: TimeZone,
    @ProtoNumber(5) val schedule: Schedule,
    @ProtoNumber(6) val ownerUserId: Uuid,
    @ProtoNumber(7) val demo: Boolean,
)

internal class BusinessDTOTest {

    private val protoBuf = ProtoBuf { encodeDefaults = true }

    @Test
    fun `should carry the business owner`() = runUnitTest {
        given()
        val ownerId = Uuid.random()
        val business = Business.stub(ownerId = ownerId)

        whenn()
        val dto = BusinessDTO.from(business)

        then()
        assertEquals(ownerId, dto.ownerUserId)
    }

    @Test
    fun `should carry whether the business is a demo`() = runUnitTest {
        given()
        val business = Business.stub(demo = true)

        whenn()
        val dto = BusinessDTO.from(business)

        then()
        assertTrue(dto.demo)
    }

    @Test
    fun `should carry the business currency`() = runUnitTest {
        given()
        val business = Business.stub(currencyCode = "PLN")

        whenn()
        val dto = BusinessDTO.from(business)

        then()
        assertEquals("PLN", dto.currencyCode)
    }

    @Test
    fun `should read a business sent before the currency as one without a currency`() = runUnitTest {
        given()
        val pinned = PinnedBusinessBeforeCurrency(
            Uuid.random(),
            "Name",
            "Address",
            TimeZone.UTC,
            Schedule(),
            Uuid.random(),
            demo = false,
        )
        val bytes = protoBuf.encodeToByteArray(PinnedBusinessBeforeCurrency.serializer(), pinned)

        whenn()
        val dto = protoBuf.decodeFromByteArray(BusinessDTO.serializer(), bytes)

        then()
        assertEquals("", dto.currencyCode)
    }

    @Test
    fun `should read a business sent before the demo flag as not a demo`() = runUnitTest {
        given()
        val pinned = PinnedBusinessBeforeDemo(Uuid.random(), "Name", "Address", TimeZone.UTC, Schedule(), Uuid.random())
        val bytes = protoBuf.encodeToByteArray(PinnedBusinessBeforeDemo.serializer(), pinned)

        whenn()
        val dto = protoBuf.decodeFromByteArray(BusinessDTO.serializer(), bytes)

        then()
        assertFalse(dto.demo)
    }

    @Test
    fun `should round trip the business owner`() = runUnitTest {
        given()
        val dto = BusinessDTO.from(Business.stub())

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessDTO.serializer(),
            protoBuf.encodeToByteArray(BusinessDTO.serializer(), dto),
        )

        then()
        assertEquals(dto, decoded)
    }

    @Test
    fun `should refuse a business sent without its owner`() = runUnitTest {
        given()
        val pinned = PinnedBusinessBeforeOwner(Uuid.random(), "Name", "Address", TimeZone.UTC, Schedule())
        val bytes = protoBuf.encodeToByteArray(PinnedBusinessBeforeOwner.serializer(), pinned)

        whenn()
        val result = runCatching { protoBuf.decodeFromByteArray(BusinessDTO.serializer(), bytes) }

        then()
        assertTrue(result.exceptionOrNull() is SerializationException)
    }
}
