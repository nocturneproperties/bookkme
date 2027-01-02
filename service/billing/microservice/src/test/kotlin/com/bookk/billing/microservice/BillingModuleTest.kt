package com.bookk.billing.microservice

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.api.operation.GetEntitlement
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.GetSubscriptionPlans
import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.domain.api.operation.HandleGooglePlayNotification
import com.bookk.billing.domain.api.operation.RecordAppStorePurchase
import com.bookk.billing.domain.api.operation.RecordGooglePlayPurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.datasource.SubscriptionStore
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.EventRelay
import com.bookk.core.data.eventstreaming.ExhaustedEventReplayer
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.billing.client.api.export.ExportUserBillingData
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import library.outbox.OutboxEventProducer
import library.outbox.OutboxRelay
import library.outbox.test.serviceScopeWithMockedInfrastructure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.module.Module
import org.koin.core.scope.Scope
import org.koin.dsl.module
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

internal class BillingModuleTest {

    private class SutFixture(serviceModule: Module) {
        val scope: Scope = serviceScopeWithMockedInfrastructure(BillingScope, serviceModule)
    }

    @Test
    fun `should send events through the outbox in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val producer = fixture.scope.get<StandardEventProducer>()

        then()
        assertTrue(producer is OutboxEventProducer)
    }

    @Test
    fun `should start the outbox relay with event handling in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val relay = fixture.scope.getOrNull<EventRelay>()

        then()
        assertTrue(relay is OutboxRelay)
    }

    @Test
    fun `should send events through the outbox in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val producer = fixture.scope.get<StandardEventProducer>()

        then()
        assertTrue(producer is OutboxEventProducer)
    }

    @Test
    fun `should start the outbox relay with event handling in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val relay = fixture.scope.getOrNull<EventRelay>()

        then()
        assertTrue(relay is OutboxRelay)
    }

    @Test
    fun `should replay parked events in the standalone microservice`() = runUnitTest {
        given()
        val fixture = SutFixture(billingModule())

        whenn()
        val replayer = fixture.scope.getOrNull<ExhaustedEventReplayer>()

        then()
        assertNotNull(replayer)
    }

    @Test
    fun `should replay parked events in the monolith`() = runUnitTest {
        given()
        val fixture = SutFixture(billingEmbeddedModule())

        whenn()
        val replayer = fixture.scope.getOrNull<ExhaustedEventReplayer>()

        then()
        assertNotNull(replayer)
    }

    @Test
    fun `should wire the subscription and the entitlement with their flag in both deployments`() = runUnitTest {
        given()
        val modules = listOf(billingModule(KEY_ENVIRONMENT::get), billingEmbeddedModule(KEY_ENVIRONMENT::get))
        val scopes = modules.map { SutFixture(it).scope }

        whenn()
        val operations = scopes.map { listOf(it.getOrNull<GetEntitlement>(), it.getOrNull<GetSubscription>()) }

        then()
        operations.flatten().forEach { assertNotNull(it) }
    }

    @Test
    fun `should record purchases once a store is connected`() = runUnitTest {
        given()
        val store = mockk<SubscriptionStore> {
            every { source } returns SubscriptionSource.APP_STORE
            coEvery { read(any()) } returns Result.success(null)
        }
        val storeModule = module { scope(BillingScope) { scoped { store } } }
        val scopes = listOf(billingModule(KEY_ENVIRONMENT::get), billingEmbeddedModule(KEY_ENVIRONMENT::get)).map {
            SutFixture(module { includes(it, storeModule) }).scope
        }
        val sourceId = SourceSubscriptionId("1000")

        whenn()
        val purchases = scopes.map {
            it.get<RecordPurchase>().invoke(Uuid.random(), isDemo = false, SubscriptionSource.APP_STORE, sourceId)
        }

        then()
        assertTrue(purchases.all { it.exceptionOrNull() is RecordPurchase.Error.PurchaseNotFound })
        scopes.forEach {
            assertNotNull(it.getOrNull<CheckOverdueSubscriptions>())
            assertNotNull(it.getOrNull<AnnounceEndedEntitlements>())
        }
    }

    @Test
    fun `should connect the App Store only when its settings are given`() = runUnitTest {
        given()
        val configured = KEY_ENVIRONMENT + appStoreEnvironment()
        val environments = listOf(KEY_ENVIRONMENT, configured)
        val modules = environments.flatMap { listOf(billingModule(it::get), billingEmbeddedModule(it::get)) }

        whenn()
        val stores = modules.map { module -> SutFixture(module).scope.getAll<SubscriptionStore>().map { it.source } }

        then()
        val appStore = listOf(SubscriptionSource.APP_STORE)
        assertEquals(listOf(emptyList(), emptyList(), appStore, appStore), stores)
    }

    @Test
    fun `should connect Google Play only when its settings are given, next to the App Store`() = runUnitTest {
        given()
        val googlePlay = KEY_ENVIRONMENT + googlePlayEnvironment()
        val environments = listOf(googlePlay, googlePlay + appStoreEnvironment())
        val modules = environments.flatMap { listOf(billingModule(it::get), billingEmbeddedModule(it::get)) }

        whenn()
        val stores = modules.map { module -> SutFixture(module).scope.getAll<SubscriptionStore>().map { it.source } }

        then()
        val onlyGooglePlay = setOf(SubscriptionSource.GOOGLE_PLAY)
        val both = setOf(SubscriptionSource.APP_STORE, SubscriptionSource.GOOGLE_PLAY)
        assertEquals(listOf(onlyGooglePlay, onlyGooglePlay, both, both), stores.map { it.toSet() })
    }

    @Test
    fun `should not start with only a part of the Google Play settings`() = runUnitTest {
        given()
        val environment = KEY_ENVIRONMENT + googlePlayEnvironment() - "APPLICATION_GOOGLE_PLAY_PACKAGE_NAME"

        whenn()
        val starts = listOf(
            runCatching { SutFixture(billingModule(environment::get)) },
            runCatching { SutFixture(billingEmbeddedModule(environment::get)) },
        )

        then()
        assertTrue(starts.all { it.isFailure })
    }

    @Test
    fun `should wire the store operations with and without the stores`() = runUnitTest {
        given()
        val connected = KEY_ENVIRONMENT + appStoreEnvironment() + googlePlayEnvironment()
        val environments = listOf(KEY_ENVIRONMENT, connected)
        val modules = environments.flatMap { listOf(billingModule(it::get), billingEmbeddedModule(it::get)) }

        whenn()
        val scopes = modules.map { SutFixture(it).scope }
        val operations = scopes.map {
            listOf(
                it.getOrNull<RecordAppStorePurchase>(),
                it.getOrNull<HandleAppStoreNotification>(),
                it.getOrNull<HandleGooglePlayNotification>(),
            )
        }

        then()
        operations.flatten().forEach { assertNotNull(it) }
    }

    @Test
    fun `should ask to try a Google Play purchase again while Google Play is not connected`() = runUnitTest {
        given()
        val modules = listOf(billingModule(KEY_ENVIRONMENT::get), billingEmbeddedModule(KEY_ENVIRONMENT::get))
        val scopes = modules.map { SutFixture(it).scope }

        whenn()
        val results = scopes.map {
            it.get<RecordGooglePlayPurchase>().invoke(Uuid.random(), isDemo = false, "purchase-token")
        }

        then()
        assertTrue(results.all { it.exceptionOrNull() is RecordPurchase.Error.StoreUnavailable })
    }

    @Test
    fun `should list the products of both stores with the configured suffix in both deployments`() = runUnitTest {
        given()
        val environments = listOf(KEY_ENVIRONMENT, KEY_ENVIRONMENT + ("APPLICATION_STORE_PRODUCT_SUFFIX" to "_dev"))
        val modules = environments.flatMap { listOf(billingModule(it::get), billingEmbeddedModule(it::get)) }

        whenn()
        val tiers = modules.map {
            SutFixture(it).scope.get<GetSubscriptionPlans>().invoke().getOrThrow().tiers.first()
        }

        then()
        val plain = "online_booking_one.monthly" to "online_booking_one"
        val suffixed = "online_booking_one_dev.monthly" to "online_booking_one_dev"
        val products = tiers.map { it.appStore.monthlyProductId to it.googlePlay.productId }
        assertEquals(listOf(plain, plain, suffixed, suffixed), products)
    }

    @Test
    fun `should not start with only a part of the App Store settings`() = runUnitTest {
        given()
        val environment = KEY_ENVIRONMENT + appStoreEnvironment() - "APPLICATION_APP_STORE_KEY_ID"

        whenn()
        val starts = listOf(
            runCatching { SutFixture(billingModule(environment::get)) },
            runCatching { SutFixture(billingEmbeddedModule(environment::get)) },
        )

        then()
        assertTrue(starts.all { it.isFailure })
    }

    @Test
    fun `should handle events and hand over the export in both deployments`() = runUnitTest {
        given()
        val modules = listOf(billingModule(KEY_ENVIRONMENT::get), billingEmbeddedModule(KEY_ENVIRONMENT::get))

        whenn()
        val scopes = modules.map { SutFixture(it).scope }

        then()
        scopes.forEach {
            assertEquals(1, it.getAll<EventHandler>().size)
            assertNotNull(it.getOrNull<ExportUserBillingData>())
            assertNotNull(it.getOrNull<DeleteExpiredTombstones>())
        }
    }

    private fun appStoreEnvironment(): Map<String, String> {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        return mapOf(
            "APPLICATION_APP_STORE_BUNDLE_ID" to "com.example.booking",
            "APPLICATION_APP_STORE_APP_ID" to "1234567890",
            "APPLICATION_APP_STORE_KEY_ID" to "ABC123DEFG",
            "APPLICATION_APP_STORE_ISSUER_ID" to "57246542-96fe-1a63-e053-0824d011072a",
            "APPLICATION_APP_STORE_PRIVATE_KEY" to Base64.encode(generator.generateKeyPair().private.encoded),
        )
    }

    private fun googlePlayEnvironment(): Map<String, String> {
        val generator = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val privateKey = Base64.encode(generator.generateKeyPair().private.encoded)
        val pem = "-----BEGIN PRIVATE KEY-----\\n$privateKey\\n-----END PRIVATE KEY-----"
        return mapOf(
            "APPLICATION_GOOGLE_PLAY_PACKAGE_NAME" to "com.example.booking",
            "APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT" to
                """{"type":"service_account","client_id":"1","client_email":"billing@example.com",""" +
                """"private_key_id":"1","private_key":"$pem"}""",
        )
    }

    private companion object {
        val KEY_ENVIRONMENT = mapOf(
            "APPLICATION_SUBJECT_MASTER_KEY" to Base64.encode(ByteArray(32) { 1 }),
            "APPLICATION_BLIND_INDEX_KEY" to Base64.encode(ByteArray(32) { 2 }),
        )
    }
}
