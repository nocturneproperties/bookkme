package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.table.SubscriptionOwnerTable
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.SubscriptionTier
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionOwnerDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(SubscriptionOwnerTable)
        val sut = SubscriptionOwnerDataSourceImpl()

        suspend fun purchaseAccountIdOf(userId: Uuid): Uuid {
            return suspendTransaction { sut.getOrCreatePurchaseAccountId(userId) }
        }
    }

    @Test
    fun `should keep one random purchase account id per owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val first = fixture.purchaseAccountIdOf(userId)
        val second = fixture.purchaseAccountIdOf(userId)
        val other = fixture.purchaseAccountIdOf(Uuid.random())

        then()
        assertEquals(first, second)
        assertNotEquals(userId, first)
        assertNotEquals(other, first)
    }

    @Test
    fun `should lock the same owner it created before`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val beforeCreated = suspendTransaction { fixture.sut.getForUpdate(userId) }
        val created = suspendTransaction { fixture.sut.getOrCreateForUpdate(userId) }
        val again = suspendTransaction { fixture.sut.getOrCreateForUpdate(userId) }
        val locked = suspendTransaction { fixture.sut.getForUpdate(userId) }

        then()
        assertNull(beforeCreated)
        assertEquals(SubscriptionOwner(userId, fixture.purchaseAccountIdOf(userId), Entitlement.NONE), created)
        assertEquals(listOf(created, created), listOf(again, locked))
    }

    @Test
    fun `should find an owner by the id the stores know`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val purchaseAccountId = fixture.purchaseAccountIdOf(userId)

        whenn()
        val found = suspendTransaction { fixture.sut.findUserId(purchaseAccountId) }
        val unknown = suspendTransaction { fixture.sut.findUserId(Uuid.random()) }

        then()
        assertEquals(userId, found)
        assertNull(unknown)
    }

    @Test
    fun `should remember the announced entitlement of one owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (userId, other) = List(2) { Uuid.random().also { fixture.purchaseAccountIdOf(it) } }
        val entitlements = listOf(
            Entitlement(SubscriptionTier.stub().benefits, Instant.parse("2027-02-01T10:00:00Z")),
            Entitlement.EVERYTHING,
            Entitlement.NONE,
        )

        whenn()
        val announced = entitlements.map {
            suspendTransaction { fixture.sut.saveAnnounced(userId, it) }
            suspendTransaction { fixture.sut.getForUpdate(userId) }?.announced
        }

        then()
        assertEquals(entitlements, announced)
        assertEquals(Entitlement.NONE, suspendTransaction { fixture.sut.getForUpdate(other) }?.announced)
    }

    @Test
    fun `should list the owners whose announced entitlement ended, the longest ago first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val ends = listOf(now, now - 1.days, now + 1.seconds, null)
        val userIds = ends.map { until ->
            val userId = Uuid.random()
            fixture.purchaseAccountIdOf(userId)
            suspendTransaction { fixture.sut.saveAnnounced(userId, Entitlement.stub(until = until)) }
            userId
        }

        whenn()
        val ended = suspendTransaction { fixture.sut.getUserIdsWithEndedEntitlement(now, limit = 10) }
        val first = suspendTransaction { fixture.sut.getUserIdsWithEndedEntitlement(now, limit = 1) }

        then()
        assertEquals(listOf(userIds[1], userIds[0]), ended)
        assertEquals(ended.take(1), first)
    }

    @Test
    fun `should replace an announced entitlement only while it is an ended one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val (ended, renewed, endless, unknown) = List(4) { Uuid.random() }
        val renewal = Entitlement.stub(until = now + 30.days)
        listOf(ended to Entitlement.stub(until = now), renewed to renewal, endless to Entitlement.EVERYTHING).forEach {
            fixture.purchaseAccountIdOf(it.first)
            suspendTransaction { fixture.sut.saveAnnounced(it.first, it.second) }
        }

        whenn()
        val replaced = listOf(ended, renewed, endless, unknown).map {
            suspendTransaction { fixture.sut.replaceEndedEntitlement(it, Entitlement.NONE, now) }
        }

        then()
        assertEquals(listOf(true, false, false, false), replaced)
        val announced = listOf(ended, renewed, endless).map {
            suspendTransaction { fixture.sut.getForUpdate(it) }?.announced
        }
        assertEquals(listOf(Entitlement.NONE, renewal, Entitlement.EVERYTHING), announced)
    }

    @Test
    fun `should delete one owner only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (userId, other) = List(2) { Uuid.random() }
        val purchaseAccountId = fixture.purchaseAccountIdOf(userId)
        val othersAccountId = fixture.purchaseAccountIdOf(other)

        whenn()
        suspendTransaction { fixture.sut.delete(userId) }

        then()
        assertNull(suspendTransaction { fixture.sut.findUserId(purchaseAccountId) })
        assertEquals(othersAccountId, suspendTransaction { fixture.sut.findPurchaseAccountId(other) })
    }

    @Test
    fun `should not create an owner by looking for their purchase account id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val found = suspendTransaction { fixture.sut.findPurchaseAccountId(userId) }

        then()
        assertNull(found)
        assertNull(suspendTransaction { fixture.sut.getForUpdate(userId) })
    }
}
