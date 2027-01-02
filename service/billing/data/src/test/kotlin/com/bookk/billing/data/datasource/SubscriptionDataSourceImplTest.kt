package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.table.SubscriptionOwnerTable
import com.bookk.billing.data.orm.table.SubscriptionTable
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.Subscription
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.SourceReference
import com.bookk.billing.domain.datasource.StoredSubscription
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.WrappedKey
import library.encryption.test.MaskingKeyWrapper
import library.encryption.test.UnkeyedBlindIndex
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SubscriptionDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(SubscriptionOwnerTable, SubscriptionTable)
        val keyWrapper = MaskingKeyWrapper(masterKeyVersion = 3)
        val blindIndex = UnkeyedBlindIndex()
        val sut = SubscriptionDataSourceImpl(keyWrapper, blindIndex)
        val owners = SubscriptionOwnerDataSourceImpl()

        suspend fun insertOwner(): Uuid {
            val userId = Uuid.random()
            suspendTransaction { owners.getOrCreatePurchaseAccountId(userId) }
            return userId
        }

        suspend fun create(
            userId: Uuid,
            subscription: Subscription,
            sourceId: String,
            readAt: Instant = Instant.parse("2027-01-01T10:00:00Z"),
            recoverable: Boolean = false,
            awaitsAcknowledgement: Boolean = false,
        ) {
            val id = SourceSubscriptionId(sourceId)
            sut.create(userId, subscription, id, readAt, recoverable, awaitsAcknowledgement)
        }
    }

    @Test
    fun `should read back every field of the owner's subscriptions only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val other = fixture.insertOwner()
        val periodEnd = Instant.parse("2027-02-01T10:00:00Z")
        val active = Subscription.stub(
            source = SubscriptionSource.GOOGLE_PLAY,
            tierId = "plus",
            period = SubscriptionPeriod.YEARLY,
            status = SubscriptionStatus.GRACE,
            trial = true,
            renews = false,
            periodEndsAt = periodEnd,
            graceEndsAt = Instant.parse("2027-02-07T10:00:00Z"),
        )
        val ended = Subscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = periodEnd,
            endedAt = Instant.parse("2027-01-05T10:00:00Z"),
        )

        whenn()
        suspendTransaction {
            fixture.create(owner, active, "first")
            fixture.create(owner, ended, "second")
            fixture.create(other, Subscription.stub(), "third")
        }
        val stored = suspendTransaction { fixture.sut.getAll(owner) }

        then()
        assertEquals(setOf(active, ended), stored.toSet())
    }

    @Test
    fun `should store the store's subscription id only sealed and as an index`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val subscription = Subscription.stub()

        whenn()
        suspendTransaction { fixture.create(owner, subscription, "purchase-token") }

        then()
        val row = suspendTransaction { SubscriptionTable.selectAll().single() }
        val sealed = row[SubscriptionTable.sealedSourceId]
        val version = row[SubscriptionTable.masterKeyVersion]
        val opened = fixture.keyWrapper.unwrap(subscription.id, WrappedKey(sealed, version))
        assertFalse(sealed.decodeToString().contains("purchase-token"))
        assertEquals("purchase-token", opened.decodeToString())
        assertEquals(3, version)
        assertEquals(fixture.blindIndex.of("purchase-token"), row[SubscriptionTable.sourceIdIndex])
    }

    @Test
    fun `should refuse the same store subscription for a second account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val other = fixture.insertOwner()
        val subscription = Subscription.stub(source = SubscriptionSource.APP_STORE)
        suspendTransaction { fixture.create(owner, subscription, "1000") }

        whenn()
        val result = runCatching {
            suspendTransaction {
                val copy = Subscription.stub(source = SubscriptionSource.APP_STORE)
                fixture.create(other, copy, "1000")
                fixture.sut.getAll(other)
            }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should allow the same id in another store`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()

        whenn()
        suspendTransaction {
            SubscriptionSource.entries.forEach {
                fixture.create(owner, Subscription.stub(source = it), "1000")
            }
        }

        then()
        assertEquals(2, suspendTransaction { fixture.sut.getAll(owner) }.size)
    }

    @Test
    fun `should never print the store's subscription id`() = runUnitTest {
        given()
        val id = SourceSubscriptionId("purchase-token")

        whenn()
        val printed = "$id"

        then()
        assertFalse("purchase-token" in printed)
    }

    @Test
    fun `should find a subscription by its id in its own store only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val subscription = Subscription.stub(source = SubscriptionSource.APP_STORE)
        val readAt = Instant.parse("2027-01-15T10:00:00Z")
        val sourceId = SourceSubscriptionId("1000")
        suspendTransaction { fixture.create(owner, subscription, "1000", readAt) }

        whenn()
        val found = suspendTransaction { fixture.sut.find(SubscriptionSource.APP_STORE, sourceId) }
        val inOtherStore = suspendTransaction { fixture.sut.find(SubscriptionSource.GOOGLE_PLAY, sourceId) }

        then()
        assertEquals(StoredSubscription(owner, subscription, readAt), found)
        assertNull(inOtherStore)
    }

    @Test
    fun `should replace the whole state of one subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val before = Subscription.stub(source = SubscriptionSource.APP_STORE)
        val other = Subscription.stub(source = SubscriptionSource.APP_STORE)
        suspendTransaction {
            fixture.create(owner, before, "1000")
            fixture.create(owner, other, "2000")
        }
        val readAt = Instant.parse("2027-01-15T10:00:00Z")
        val after = before.copy(
            tierId = "plus",
            period = SubscriptionPeriod.YEARLY,
            status = SubscriptionStatus.EXPIRED,
            trial = !before.trial,
            renews = !before.renews,
            periodEndsAt = readAt,
            graceEndsAt = readAt,
            endedAt = readAt,
        )

        whenn()
        suspendTransaction { fixture.sut.update(after, readAt, recoverable = false, awaitsAcknowledgement = false) }

        then()
        val found = suspendTransaction {
            fixture.sut.find(SubscriptionSource.APP_STORE, SourceSubscriptionId("1000"))
        }
        assertEquals(StoredSubscription(owner, after, readAt), found)
        assertEquals(setOf(after, other), suspendTransaction { fixture.sut.getAll(owner) }.toSet())
    }

    @Test
    fun `should give the subscriptions whose period ended in the range and that are not known to have expired`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val owner = fixture.insertOwner()
            val now = Instant.parse("2027-01-15T10:00:00Z")
            val since = now - 30.days
            val renewing = Subscription.stub(periodEndsAt = now)
            val inGrace = Subscription.stub(status = SubscriptionStatus.GRACE, periodEndsAt = since + 1.seconds)
            val current = Subscription.stub(periodEndsAt = now + 1.seconds)
            val givenUp = Subscription.stub(periodEndsAt = since)
            val expired = Subscription.stub(status = SubscriptionStatus.EXPIRED, periodEndsAt = now - 1.days)
            suspendTransaction {
                listOf(renewing, inGrace, current, givenUp, expired).forEach {
                    fixture.create(owner, it, "${it.id}")
                }
            }

            whenn()
            val overdue = suspendTransaction { fixture.sut.getIdsToCheck(since, since, now) }

            then()
            assertEquals(setOf(renewing.id, inGrace.id), overdue.toSet())
        }

    @Test
    fun `should give expired subscriptions the store may still recover for longer than the others`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val now = Instant.parse("2027-03-15T10:00:00Z")
        val since = now - 30.days
        val recoverableSince = now - 62.days
        val expired = Subscription.stub(status = SubscriptionStatus.EXPIRED)
        val recoverable = expired.copy(id = Uuid.random(), periodEndsAt = recoverableSince + 1.seconds)
        val givenUp = expired.copy(id = Uuid.random(), periodEndsAt = recoverableSince)
        val current = expired.copy(id = Uuid.random(), periodEndsAt = now + 1.seconds)
        val ended = expired.copy(id = Uuid.random(), periodEndsAt = now - 1.days)
        val silent = Subscription.stub(periodEndsAt = since)
        suspendTransaction {
            listOf(recoverable, givenUp, current).forEach {
                fixture.create(owner, it, "${it.id}", recoverable = true)
            }
            listOf(ended, silent).forEach { fixture.create(owner, it, "${it.id}") }
        }

        whenn()
        val overdue = suspendTransaction { fixture.sut.getIdsToCheck(since, recoverableSince, now) }

        then()
        assertEquals(listOf(recoverable.id), overdue)
    }

    @Test
    fun `should replace whether the store may still recover a subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val since = now - 30.days
        val (failed, ended) = List(2) {
            Subscription.stub(status = SubscriptionStatus.EXPIRED, periodEndsAt = now - 1.days)
        }
        suspendTransaction {
            fixture.create(owner, failed, "failed", recoverable = false)
            fixture.create(owner, ended, "ended", recoverable = true)
        }

        whenn()
        suspendTransaction {
            fixture.sut.update(failed, now, recoverable = true, awaitsAcknowledgement = false)
            fixture.sut.update(ended, now, recoverable = false, awaitsAcknowledgement = false)
        }

        then()
        assertEquals(listOf(failed.id), suspendTransaction { fixture.sut.getIdsToCheck(since, since, now) })
    }

    @Test
    fun `should check a purchase until it is acknowledged, but not for ever`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val now = Instant.parse("2027-01-15T10:00:00Z")
        val since = now - 30.days
        val source = SubscriptionSource.GOOGLE_PLAY
        val (acknowledged, waiting) = List(2) { Subscription.stub(source = source, periodEndsAt = now + 30.days) }
        val givenUp = Subscription.stub(source = source, periodEndsAt = since)
        suspendTransaction {
            listOf(acknowledged, waiting, givenUp).forEach {
                fixture.create(owner, it, "${it.id}", awaitsAcknowledgement = true)
            }
        }

        whenn()
        val before = suspendTransaction { fixture.sut.getIdsToCheck(since, since, now) }
        suspendTransaction { fixture.sut.markAcknowledged(source, SourceSubscriptionId("${acknowledged.id}")) }
        val after = suspendTransaction { fixture.sut.getIdsToCheck(since, since, now) }

        then()
        assertEquals(setOf(acknowledged.id, waiting.id), before.toSet())
        assertEquals(listOf(waiting.id), after)
    }

    @Test
    fun `should open the store's id of one subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val subscription = Subscription.stub(source = SubscriptionSource.GOOGLE_PLAY)
        suspendTransaction { fixture.create(owner, subscription, "purchase-token") }

        whenn()
        val references = suspendTransaction {
            listOf(subscription.id, Uuid.random()).map { fixture.sut.findSourceReference(it) }
        }

        then()
        val expected = SourceReference(SubscriptionSource.GOOGLE_PLAY, SourceSubscriptionId("purchase-token"))
        assertEquals(listOf(expected, null), references)
    }

    @Test
    fun `should group the subscriptions of the asked owners only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (first, second, without, other) = List(4) { fixture.insertOwner() }
        val (one, two, three, others) = List(4) { Subscription.stub() }
        suspendTransaction {
            fixture.create(first, one, "one")
            fixture.create(first, two, "two")
            fixture.create(second, three, "three")
            fixture.create(other, others, "others")
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getAllOf(listOf(first, second, without)) }
        val ofNobody = suspendTransaction { fixture.sut.getAllOf(emptyList()) }

        then()
        val expected = mapOf(first to setOf(one, two), second to setOf(three))
        assertEquals(expected, found.mapValues { it.value.toSet() })
        assertEquals(emptyMap<Uuid, List<Subscription>>(), ofNobody)
    }

    @Test
    fun `should delete the subscriptions of one owner only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val owner = fixture.insertOwner()
        val other = fixture.insertOwner()
        val othersOwn = Subscription.stub()
        suspendTransaction {
            fixture.create(owner, Subscription.stub(), "first")
            fixture.create(owner, Subscription.stub(), "second")
            fixture.create(other, othersOwn, "third")
        }

        whenn()
        suspendTransaction { fixture.sut.deleteAll(owner) }

        then()
        assertEquals(emptyList<Subscription>(), suspendTransaction { fixture.sut.getAll(owner) })
        assertEquals(listOf(othersOwn), suspendTransaction { fixture.sut.getAll(other) })
    }
}
