package com.bookk.billing.microservice

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.entity.Entitlement
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteUserBillingData
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.core.data.ExposedTransactionManager
import com.bookk.core.data.database.createDatabase
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runIntegrationTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import library.outbox.orm.table.OutboxEventTable
import library.outbox.test.serviceScopeWithMockedInfrastructure
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.koin.core.scope.Scope
import org.koin.dsl.module
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.uuid.Uuid

internal class SubscriptionRecordingMariaDbTest {

    companion object {
        private const val PASSWORD = "test-password"
        private const val PORT = 3306
        private const val DELIVERIES = 6
        private val KEY_ENVIRONMENT = mapOf(
            "APPLICATION_SUBJECT_MASTER_KEY" to Base64.encode(ByteArray(32) { 1 }),
            "APPLICATION_BLIND_INDEX_KEY" to Base64.encode(ByteArray(32) { 2 }),
        )
        private val container = GenericContainer(DockerImageName.parse("mariadb:11.8.3-ubi9"))
            .withEnv("MARIADB_ROOT_PASSWORD", PASSWORD)
            .withExposedPorts(PORT)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*", 2))
        private lateinit var transactionManager: ExposedTransactionManager

        @JvmStatic
        @BeforeAll
        fun startMariaDb() {
            container.start()
            val database = createDatabase(
                schemaName = BILLING_SCHEMA,
                dbUrl = "mariadb://${container.host}",
                dbPort = container.getMappedPort(PORT).toString(),
                dbUsername = "root",
                dbPassword = PASSWORD,
            )
            transactionManager = ExposedTransactionManager(database)
            transaction(database) {
                exec("UPDATE feature_flag SET enabled = TRUE WHERE name = 'subscription_required'")
            }
        }
    }

    private class FakeStore : SubscriptionStore {
        override val source = SubscriptionSource.APP_STORE
        val states = ConcurrentHashMap<String, StoreSubscription>()
        val heldReads = ConcurrentHashMap<String, HeldRead>()
        val acknowledged = CopyOnWriteArrayList<String>()

        @Volatile
        var acceptsAcknowledgements = true

        override suspend fun read(sourceId: SourceSubscriptionId): Result<StoreSubscription?> {
            val state = states[sourceId.value]
            heldReads.remove(sourceId.value)?.hold()
            return Result.success(state)
        }

        override suspend fun acknowledge(
            sourceId: SourceSubscriptionId,
            subscription: StoreSubscription,
        ): Result<Unit> {
            if (!acceptsAcknowledgements) return Result.failure(IllegalStateException("down"))

            acknowledged += sourceId.value
            states[sourceId.value] = subscription.copy(awaitsAcknowledgement = false)
            return Result.success(Unit)
        }
    }

    private class HeldRead {
        val started = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()

        suspend fun hold() {
            started.complete(Unit)
            released.await()
        }
    }

    private class SutFixture {
        val now = Clock.System.now()
        val store = FakeStore()
        val sourceId = SourceSubscriptionId(Uuid.random().toString())
        val scope: Scope = serviceScopeWithMockedInfrastructure(
            BillingScope,
            module {
                includes(billingEmbeddedModule(KEY_ENVIRONMENT::get))
                scope(BillingScope) { scoped<SubscriptionStore> { store } }
            },
        ).apply { declare<TransactionManager>(transactionManager, allowOverride = true) }

        fun storeReports(state: StoreSubscription, id: SourceSubscriptionId = sourceId) {
            store.states[id.value] = state
        }

        suspend fun buy(userId: Uuid, id: SourceSubscriptionId = sourceId): Result<Unit> {
            return scope.get<RecordPurchase>().invoke(userId, isDemo = false, store.source, id)
        }

        suspend fun notifyOfChange(id: SourceSubscriptionId = sourceId): Result<Unit> {
            return scope.get<RefreshSubscription>().invoke(store.source, id)
        }

        suspend fun erase(userId: Uuid): Result<Unit> {
            return scope.get<DeleteUserBillingData>().invoke(userId)
        }

        suspend fun entitlementOf(userId: Uuid): Entitlement {
            return scope.get<GetEntitlement>().invoke(userId).getOrThrow()
        }

        suspend fun eventsSentAbout(userId: Uuid): Long = inTransaction {
            OutboxEventTable.selectAll().where { OutboxEventTable.partitionKey eq userId.toString() }.count()
        }

        suspend fun <T> inTransaction(block: suspend () -> T): T {
            return transactionManager.transactionOrThrow { block() }
        }
    }

    @Test
    fun `should give a purchase two accounts send at once to only one of them`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userIds = List(2) { Uuid.random() }
        fixture.storeReports(StoreSubscription.stub(periodEndsAt = fixture.now + 30.days))

        whenn()
        val results = withContext(Dispatchers.IO) {
            userIds.map { async { fixture.buy(it) } }.awaitAll()
        }

        then()
        val refusal = results.single { it.isFailure }.exceptionOrNull()
        assertTrue(refusal is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
        val winner = userIds[results.indexOfFirst { it.isSuccess }]
        val loser = userIds.single { it != winner }
        assertTrue(fixture.entitlementOf(winner).benefits.features.isNotEmpty())
        assertEquals(Entitlement.NONE, fixture.entitlementOf(loser))
        assertEquals(listOf(1L, 0L), listOf(winner, loser).map { fixture.eventsSentAbout(it) })
    }

    @Test
    fun `should record a purchase and its repeated notifications at once a single time`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val overview = fixture.scope.get<GetSubscription>().invoke(userId, isDemo = false).getOrThrow()
        fixture.storeReports(
            StoreSubscription.stub(overview.purchaseAccountId, periodEndsAt = fixture.now + 30.days),
        )

        whenn()
        val results = withContext(Dispatchers.IO) {
            val deliveries = List(DELIVERIES) { async { fixture.notifyOfChange() } }
            (deliveries + async { fixture.buy(userId) }).awaitAll()
        }

        then()
        assertTrue(results.all { it.isSuccess }) { "$results" }
        assertEquals(1, fixture.inTransaction { fixture.scope.get<SubscriptionDataSource>().getAll(userId) }.size)
        assertEquals(1, fixture.eventsSentAbout(userId))
    }

    @Test
    fun `should never leave two active plans after a plan change reported many times at once`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val newId = SourceSubscriptionId(Uuid.random().toString())
        val old = StoreSubscription.stub(tierId = "plus", periodEndsAt = fixture.now + 30.days)
        fixture.storeReports(old)
        fixture.buy(userId).getOrThrow()
        fixture.storeReports(old.copy(tierId = "solo", replacedSourceId = fixture.sourceId), newId)
        val heldRead = HeldRead()
        fixture.store.heldReads[fixture.sourceId.value] = heldRead

        whenn()
        val results = withContext(Dispatchers.IO) {
            val readBeforeTheChange = async { fixture.notifyOfChange() }
            heldRead.started.await()
            val deliveries = List(DELIVERIES) { async { fixture.notifyOfChange(newId) } }
            val recorded = (deliveries + async { fixture.buy(userId, newId) }).awaitAll()
            heldRead.released.complete(Unit)
            recorded + readBeforeTheChange.await()
        }

        then()
        assertTrue(results.all { it.isSuccess }) { "$results" }
        val subscriptions = fixture.inTransaction { fixture.scope.get<SubscriptionDataSource>().getAll(userId) }
        assertEquals(2, subscriptions.size)
        assertEquals("solo", subscriptions.single { it.isActiveAt(Clock.System.now()) }.tierId)
        assertEquals(1, fixture.entitlementOf(userId).benefits.maxBusinesses)
        assertEquals(2, fixture.eventsSentAbout(userId))
    }

    @Test
    fun `should keep the newer state when an older read finishes last`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val active = StoreSubscription.stub(periodEndsAt = fixture.now + 30.days)
        fixture.storeReports(active)
        fixture.buy(userId).getOrThrow()
        val heldRead = HeldRead()
        fixture.store.heldReads[fixture.sourceId.value] = heldRead

        whenn()
        withContext(Dispatchers.IO) {
            val slowDelivery = async { fixture.notifyOfChange() }
            heldRead.started.await()
            fixture.storeReports(active.copy(status = SubscriptionStatus.EXPIRED, endedAt = fixture.now - 1.hours))
            fixture.notifyOfChange().getOrThrow()
            heldRead.released.complete(Unit)
            slowDelivery.await().getOrThrow()
        }

        then()
        assertEquals(Entitlement.NONE, fixture.entitlementOf(userId))
        assertEquals(2, fixture.eventsSentAbout(userId))
    }

    @Test
    fun `should learn of an ended subscription whose notification was lost`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val active = StoreSubscription.stub(periodEndsAt = fixture.now - 1.hours)
        fixture.storeReports(active)
        fixture.buy(userId).getOrThrow()
        fixture.storeReports(active.copy(status = SubscriptionStatus.EXPIRED, endedAt = fixture.now - 1.hours))

        whenn()
        val result = fixture.scope.get<CheckOverdueSubscriptions>().invoke()

        then()
        assertTrue(result.isSuccess)
        assertEquals(Entitlement.NONE, fixture.entitlementOf(userId))
        assertEquals(2, fixture.eventsSentAbout(userId))
    }

    @Test
    fun `should acknowledge later a purchase whose acknowledgement failed`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val purchase = StoreSubscription.stub(periodEndsAt = fixture.now + 30.days, awaitsAcknowledgement = true)
        fixture.storeReports(purchase)
        fixture.store.acceptsAcknowledgements = false
        val bought = fixture.buy(userId)
        val entitlement = fixture.entitlementOf(userId)
        val acknowledgedAtFirst = fixture.store.acknowledged.toList()
        fixture.store.acceptsAcknowledgements = true

        whenn()
        val checks = List(2) { fixture.scope.get<CheckOverdueSubscriptions>().invoke() }

        then()
        assertTrue(bought.isSuccess)
        assertTrue(entitlement.benefits.features.isNotEmpty())
        assertEquals(emptyList<String>(), acknowledgedAtFirst)
        assertTrue(checks.all { it.isSuccess })
        assertEquals(listOf(fixture.sourceId.value), fixture.store.acknowledged)
    }

    @Test
    fun `should give access back when the notification of a recovered payment was lost`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val periodEndsAt = fixture.now - 40.days
        val unpaid = StoreSubscription.stub(
            status = SubscriptionStatus.EXPIRED,
            periodEndsAt = periodEndsAt,
            endedAt = periodEndsAt,
            recoverable = true,
        )
        fixture.storeReports(unpaid)
        fixture.buy(userId).getOrThrow()
        val whileUnpaid = fixture.entitlementOf(userId)
        fixture.storeReports(StoreSubscription.stub(periodEndsAt = fixture.now + 30.days))

        whenn()
        val result = fixture.scope.get<CheckOverdueSubscriptions>().invoke()

        then()
        assertTrue(result.isSuccess)
        assertEquals(Entitlement.NONE, whileUnpaid)
        assertTrue(fixture.entitlementOf(userId).benefits.features.isNotEmpty())
    }

    @Test
    fun `should announce once that an entitlement ran out`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val endedAt = fixture.now - 2.days
        fixture.storeReports(StoreSubscription.stub(renews = false, periodEndsAt = endedAt))
        fixture.buy(userId).getOrThrow()
        fixture.inTransaction {
            fixture.scope.get<SubscriptionOwnerDataSource>().saveAnnounced(userId, Entitlement.stub(until = endedAt))
        }

        whenn()
        val results = List(2) { fixture.scope.get<AnnounceEndedEntitlements>().invoke() }

        then()
        assertTrue(results.all { it.isSuccess })
        assertEquals(1, fixture.eventsSentAbout(userId))
    }

    @Test
    fun `should leave nothing of an erased owner whose purchase arrives at the same time`() = runIntegrationTest {
        given()
        val fixtures = List(DELIVERIES) { SutFixture() }
        val userIds = fixtures.map { Uuid.random() }
        fixtures.forEach { it.storeReports(StoreSubscription.stub(periodEndsAt = it.now + 30.days)) }

        whenn()
        val results = withContext(Dispatchers.IO) {
            fixtures.zip(userIds).flatMap { (fixture, userId) ->
                listOf(async { fixture.buy(userId) }, async { fixture.erase(userId) })
            }.awaitAll()
        }

        then()
        val refusals = results.mapNotNull { it.exceptionOrNull() }
        assertTrue(refusals.all { it is Error.OperationNotAllowed }) { "$refusals" }
        fixtures.zip(userIds).forEach { (fixture, userId) ->
            assertNull(fixture.inTransaction { fixture.scope.get<SubscriptionOwnerDataSource>().getForUpdate(userId) })
            assertTrue(fixture.buy(userId).exceptionOrNull() is Error.OperationNotAllowed)
        }
    }

    @Test
    fun `should let a new account restore the subscription of a deleted one`() = runIntegrationTest {
        given()
        val fixture = SutFixture()
        val deletedUserId = Uuid.random()
        val newUserId = Uuid.random()
        val oldAccount = fixture.scope.get<GetSubscription>().invoke(deletedUserId, isDemo = false).getOrThrow()
        fixture.storeReports(
            StoreSubscription.stub(oldAccount.purchaseAccountId, periodEndsAt = fixture.now + 30.days),
        )
        fixture.buy(deletedUserId).getOrThrow()
        val whileOldAccountExists = fixture.buy(newUserId)
        fixture.erase(deletedUserId).getOrThrow()

        whenn()
        val restored = fixture.buy(newUserId)
        val renewal = fixture.notifyOfChange()

        then()
        val refusal = whileOldAccountExists.exceptionOrNull()
        assertTrue(refusal is RecordPurchase.Error.PurchaseUsedByAnotherAccount)
        assertTrue(restored.isSuccess && renewal.isSuccess)
        assertTrue(fixture.entitlementOf(newUserId).benefits.features.isNotEmpty())
        assertEquals(Entitlement.NONE, fixture.entitlementOf(deletedUserId))
    }
}
