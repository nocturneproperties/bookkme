package com.bookk.server.billing.client.api.event

import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class BillingEventTest {

    @Test
    fun `should carry every kind of entitlement and keep one owner's changes in order`() = runUnitTest {
        given()
        val format = ProtoBuf { encodeDefaults = true }
        val userId = Uuid.random()
        val occurredAt = Instant.parse("2027-01-15T10:00:00Z")
        val events = listOf(Entitlement.stub(), Entitlement.NONE, Entitlement.EVERYTHING).map {
            BillingEvent.EntitlementChanged(userId, it, occurredAt)
        }

        whenn()
        val decoded = events.map {
            format.decodeFromByteArray<BillingEvent.EntitlementChanged>(format.encodeToByteArray(it))
        }

        then()
        assertEquals(events, decoded)
        assertEquals(setOf(userId.toString()), decoded.map { it.partitionKey }.toSet())
        assertEquals(setOf("billing.entitlement_changed"), decoded.map { it.topic }.toSet())
    }
}
