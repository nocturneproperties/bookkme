package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionOverview
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.GetSubscription
import com.bookk.billing.domain.api.operation.RecordAppStorePurchase
import com.bookk.billing.domain.api.operation.RecordPurchase
import com.bookk.billing.domain.impl.appstore.AppStoreServers
import com.bookk.billing.domain.impl.appstore.AppStoreTestSettings
import com.bookk.billing.domain.impl.appstore.FakeAppStore
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class RecordAppStorePurchaseImplTest {

    private class SutFixture(
        rootCertificate: ByteArray = SignedAppStoreData.ROOT_CERTIFICATE,
        isConnected: Boolean = true,
    ) {
        val userId = Uuid.random()
        val overview = SubscriptionOverview.stub()
        val appStore = FakeAppStore()
        val servers = AppStoreServers(AppStoreTestSettings.create(), rootCertificate, appStore.httpClient)
        val recordPurchase = mockk<RecordPurchase> {
            coEvery { this@mockk.invoke(any(), any(), any(), any()) } returns Result.success(Unit)
        }
        val getSubscription = mockk<GetSubscription> {
            coEvery { this@mockk.invoke(userId, isDemo = false) } returns Result.success(overview)
        }
        val sut = RecordAppStorePurchaseImpl(
            servers.takeIf { isConnected },
            SubscriptionTiers.OFFERED,
            recordPurchase,
            getSubscription,
        )

        fun signedTransaction(changes: Map<String, Any> = emptyMap()): String {
            return SignedAppStoreData.sign(
                mapOf(
                    "originalTransactionId" to TRANSACTION_ID,
                    "bundleId" to AppStoreTestSettings.BUNDLE_ID,
                    "productId" to "online_booking_one.monthly",
                    "environment" to "Production",
                    "signedDate" to SIGNED_AT,
                ) + changes,
            )
        }

        fun verifyNothingRecorded() {
            coVerify(exactly = 0) { recordPurchase(any(), any(), any(), any()) }
        }
    }

    @Test
    fun `should record the purchase and answer what the owner has now`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, fixture.signedTransaction())

        then()
        assertEquals(fixture.overview, result.getOrThrow())
        coVerify(exactly = 1) {
            fixture.recordPurchase(
                fixture.userId,
                isDemo = false,
                SubscriptionSource.APP_STORE,
                SourceSubscriptionId(TRANSACTION_ID),
            )
        }
    }

    @Test
    fun `should answer the same when the app sends a transaction again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val signedTransaction = fixture.signedTransaction()

        whenn()
        val results = List(2) { fixture.sut(fixture.userId, isDemo = false, signedTransaction) }

        then()
        assertEquals(List(2) { fixture.overview }, results.map { it.getOrThrow() })
    }

    @Test
    fun `should record a sandbox purchase under its own id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val signedTransaction = fixture.signedTransaction(mapOf("environment" to "Sandbox"))

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, signedTransaction)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.recordPurchase(any(), any(), any(), SourceSubscriptionId("sandbox:$TRANSACTION_ID"))
        }
    }

    @Test
    fun `should refuse a transaction that Apple did not sign`() = runUnitTest {
        given()
        val fixture = SutFixture(AppStoreServers.APPLE_ROOT_CERTIFICATE)
        val transactions = listOf(fixture.signedTransaction(), "not a transaction", "")

        whenn()
        val results = transactions.map { fixture.sut(fixture.userId, isDemo = false, it) }

        then()
        results.forEach { assertTrue(it.exceptionOrNull() is RecordAppStorePurchase.Error.PurchaseInvalid) }
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a transaction changed after Apple signed it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val (header, _, signature) = fixture.signedTransaction().split(".")
        val otherPayload = fixture.signedTransaction(mapOf("originalTransactionId" to "555")).split(".")[1]

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, "$header.$otherPayload.$signature")

        then()
        assertTrue(result.exceptionOrNull() is RecordAppStorePurchase.Error.PurchaseInvalid)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a purchase made in another app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val signedTransaction = fixture.signedTransaction(mapOf("bundleId" to "com.example.other"))

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, signedTransaction)

        then()
        assertTrue(result.exceptionOrNull() is RecordAppStorePurchase.Error.PurchaseInvalid)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should refuse a product no tier is sold as`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val signedTransaction = fixture.signedTransaction(mapOf("productId" to "online_booking_studio.monthly"))

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, signedTransaction)

        then()
        assertTrue(result.exceptionOrNull() is RecordAppStorePurchase.Error.ProductUnknown)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should ask to try again while the App Store is not connected`() = runUnitTest {
        given()
        val fixture = SutFixture(isConnected = false)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, fixture.signedTransaction())

        then()
        assertTrue(result.exceptionOrNull() is RecordAppStorePurchase.Error.StoreUnavailable)
        fixture.verifyNothingRecorded()
    }

    @Test
    fun `should pass on why a purchase could not be recorded`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refusal = RecordPurchase.Error.PurchaseUsedByAnotherAccount()
        coEvery { fixture.recordPurchase(any(), any(), any(), any()) } returns Result.failure(refusal)

        whenn()
        val result = fixture.sut(fixture.userId, isDemo = false, fixture.signedTransaction())

        then()
        assertEquals(refusal, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.getSubscription(any(), any()) }
    }

    private companion object {
        const val TRANSACTION_ID = "2000000123456789"
        const val SIGNED_AT = 1_830_000_000_000
    }
}
