package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.model.Environment
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionPeriod
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.entity.SubscriptionStatus
import com.bookk.billing.domain.datasource.StoreReadError
import com.bookk.billing.domain.datasource.StoreSubscription
import com.bookk.billing.domain.impl.appstore.FakeAppStore.LastTransaction
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData.TRANSACTION_ID
import com.bookk.billing.domain.impl.tier.SubscriptionTiers
import com.bookk.core.test.CapturedLog
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppStoreSubscriptionStoreTest {

    private class SutFixture(rootCertificate: ByteArray = SignedAppStoreData.ROOT_CERTIFICATE) {
        val purchaseAccountId = Uuid.random()
        val periodEndsAt = Instant.parse("2027-02-15T10:00:00Z")
        val graceEndsAt = periodEndsAt + 16.days
        val sourceId = SourceSubscriptionId(TRANSACTION_ID)
        val appStore = FakeAppStore()
        val sut = AppStoreSubscriptionStore(
            AppStoreServers(AppStoreTestSettings.create(), rootCertificate, appStore.httpClient),
            SubscriptionTiers.offered(),
        )

        fun lastTransaction(
            status: Int = ACTIVE,
            originalTransactionId: String = TRANSACTION_ID,
            transaction: Map<String, Any> = emptyMap(),
            renewalInfo: Map<String, Any> = emptyMap(),
        ): LastTransaction {
            val signedTransaction = SignedAppStoreData.signTransaction(
                mapOf(
                    "originalTransactionId" to originalTransactionId,
                    "expiresDate" to periodEndsAt.toEpochMilliseconds(),
                    "appAccountToken" to "$purchaseAccountId",
                ) + transaction,
            )
            val signedRenewalInfo = SignedAppStoreData.signRenewalInfo(renewalInfo)
            return LastTransaction(originalTransactionId, status, signedTransaction, signedRenewalInfo)
        }
    }

    @Test
    fun `should read an active subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.appStore.answersWith(listOf(fixture.lastTransaction()))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        val expected = StoreSubscription(
            purchaseAccountId = fixture.purchaseAccountId,
            tierId = "salon",
            period = SubscriptionPeriod.YEARLY,
            status = SubscriptionStatus.ACTIVE,
            trial = false,
            renews = true,
            periodEndsAt = fixture.periodEndsAt,
            graceEndsAt = null,
            endedAt = null,
            recoverable = false,
            replacedSourceId = null,
            awaitsAcknowledgement = false,
        )
        assertEquals(SubscriptionSource.APP_STORE, fixture.sut.source)
        assertEquals(expected, state)
    }

    @Test
    fun `should read a free trial whose renewal is turned off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val trial = fixture.lastTransaction(
            transaction = mapOf("offerType" to 1, "offerDiscountType" to "FREE_TRIAL"),
            renewalInfo = mapOf("autoRenewStatus" to 0),
        )
        fixture.appStore.answersWith(listOf(trial))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(true, state?.trial)
        assertEquals(false, state?.renews)
        assertEquals(SubscriptionStatus.ACTIVE, state?.status)
    }

    @Test
    fun `should not call a paid introductory offer a trial`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val offer = mapOf("offerType" to 1, "offerDiscountType" to "PAY_UP_FRONT")
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(transaction = offer)))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(false, state?.trial)
    }

    @Test
    fun `should keep a subscription in grace until the App Store's grace period ends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val grace = mapOf("gracePeriodExpiresDate" to fixture.graceEndsAt.toEpochMilliseconds())
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(BILLING_GRACE_PERIOD, renewalInfo = grace)))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals(SubscriptionStatus.GRACE, state?.status)
        assertEquals(fixture.graceEndsAt, state?.graceEndsAt)
        assertNull(state?.endedAt)
    }

    @Test
    fun `should end a subscription at its grace end, or at its period end without one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val grace = mapOf("gracePeriodExpiresDate" to fixture.graceEndsAt.toEpochMilliseconds())
        val ended = listOf(
            fixture.lastTransaction(BILLING_RETRY, renewalInfo = grace),
            fixture.lastTransaction(BILLING_RETRY),
            fixture.lastTransaction(EXPIRED),
        )

        whenn()
        val states = ended.map {
            fixture.appStore.answersWith(listOf(it))
            fixture.sut.read(fixture.sourceId).getOrThrow()
        }

        then()
        assertEquals(List(3) { SubscriptionStatus.EXPIRED }, states.map { it?.status })
        assertEquals(
            listOf(fixture.graceEndsAt, fixture.periodEndsAt, fixture.periodEndsAt),
            states.map { it?.endedAt },
        )
    }

    @Test
    fun `should call a subscription recoverable only while the App Store retries its payment without access`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val statuses = listOf(ACTIVE, BILLING_GRACE_PERIOD, BILLING_RETRY, EXPIRED, REVOKED)

            whenn()
            val recoverable = statuses.filter {
                fixture.appStore.answersWith(listOf(fixture.lastTransaction(it)))
                requireNotNull(fixture.sut.read(fixture.sourceId).getOrThrow()).recoverable
            }

            then()
            assertEquals(listOf(BILLING_RETRY), recoverable)
        }

    @Test
    fun `should end a refunded subscription at the refund, or at its period end if that came first`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val refundedEarly = fixture.periodEndsAt - 20.days
        val refundedLate = fixture.periodEndsAt + 20.days

        whenn()
        val states = listOf(refundedEarly, refundedLate).map { refundedAt ->
            val refund = mapOf("revocationDate" to refundedAt.toEpochMilliseconds())
            fixture.appStore.answersWith(listOf(fixture.lastTransaction(REVOKED, transaction = refund)))
            fixture.sut.read(fixture.sourceId).getOrThrow()
        }

        then()
        assertEquals(List(2) { SubscriptionStatus.EXPIRED }, states.map { it?.status })
        assertEquals(listOf(refundedEarly, fixture.periodEndsAt), states.map { it?.endedAt })
    }

    @Test
    fun `should find the subscription among the customer's other ones`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val other = fixture.lastTransaction(
            originalTransactionId = "555",
            transaction = mapOf("productId" to "online_booking_one.monthly"),
        )
        fixture.appStore.answersWith(listOf(other), listOf(fixture.lastTransaction()))

        whenn()
        val state = fixture.sut.read(fixture.sourceId).getOrThrow()

        then()
        assertEquals("salon", state?.tierId)
    }

    @Test
    fun `should ask the server of the environment the subscription was bought in`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sandbox = mapOf("environment" to "Sandbox")
        val sandboxId = AppStoreSubscriptionId(Environment.SANDBOX, TRANSACTION_ID).toSourceId()
        fixture.appStore.answersWith(listOf(fixture.lastTransaction()))
        fixture.sut.read(fixture.sourceId).getOrThrow()
        fixture.appStore.answersWith(
            listOf(fixture.lastTransaction(transaction = sandbox, renewalInfo = sandbox)),
        )

        whenn()
        val state = fixture.sut.read(sandboxId).getOrThrow()

        then()
        assertEquals("salon", state?.tierId)
        assertEquals(
            listOf(
                "https://api.storekit.apple.com/inApps/v1/subscriptions/$TRANSACTION_ID",
                "https://api.storekit-sandbox.apple.com/inApps/v1/subscriptions/$TRANSACTION_ID",
            ),
            fixture.appStore.requests.map { it.url.toString() },
        )
    }

    @Test
    fun `should tell that the App Store does not know a subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val notFound = listOf(ACCOUNT_NOT_FOUND, ORIGINAL_TRANSACTION_ID_NOT_FOUND, TRANSACTION_ID_NOT_FOUND)

        whenn()
        val refused = notFound.map {
            fixture.appStore.refusesWith(404, it)
            fixture.sut.read(fixture.sourceId)
        }
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(originalTransactionId = "555")))
        val missing = fixture.sut.read(fixture.sourceId)

        then()
        (refused + missing).forEach {
            assertTrue(it.isSuccess)
            assertNull(it.getOrThrow())
        }
    }

    @Test
    fun `should fail and log the reason without the transaction id when the App Store refuses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val log = CapturedLog(AppStoreServer::class.java.name)

        whenn()
        val results = log.use {
            listOf(401 to 4010000L, 404 to RETRYABLE_NOT_FOUND, 429 to 4290000L).map { (status, code) ->
                fixture.appStore.refusesWith(status, code)
                fixture.sut.read(fixture.sourceId)
            }
        }

        then()
        assertTrue(results.all { it.isFailure })
        val lines = log.linesVisibleInProduction()
        assertEquals("App Store refused a request with HTTP 401, error 4010000", lines.first())
        assertEquals(3, lines.size)
        assertFalse(lines.any { TRANSACTION_ID in it })
    }

    @Test
    fun `should refuse an answer that Apple did not sign`() = runUnitTest {
        given()
        val fixture = SutFixture(AppStoreServers.APPLE_ROOT_CERTIFICATE)
        fixture.appStore.answersWith(listOf(fixture.lastTransaction()))

        whenn()
        val result = fixture.sut.read(fixture.sourceId)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should refuse a subscription of another app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherApp = mapOf("bundleId" to "com.example.other")
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(transaction = otherApp)))

        whenn()
        val result = fixture.sut.read(fixture.sourceId)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should fail when no tier is sold as the product`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val unknown = mapOf("productId" to "online_booking_studio.monthly")
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(transaction = unknown)))

        whenn()
        val result = fixture.sut.read(fixture.sourceId)

        then()
        assertTrue(result.exceptionOrNull() is StoreReadError.ProductUnknown)
    }

    @Test
    fun `should fail on a status it does not know`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.appStore.answersWith(listOf(fixture.lastTransaction(status = 9)))

        whenn()
        val result = fixture.sut.read(fixture.sourceId)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should give up on the App Store after 10 seconds`() = runUnitTest {
        given()
        val httpClient = appStoreHttpClient()

        whenn()
        val timeout = httpClient.callTimeoutMillis

        then()
        assertEquals(10_000, timeout)
    }

    @Test
    fun `should have nothing to acknowledge in the App Store`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut.acknowledge(fixture.sourceId, StoreSubscription.stub())

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.appStore.requests.isEmpty())
    }

    private companion object {
        const val ACTIVE = 1
        const val EXPIRED = 2
        const val BILLING_RETRY = 3
        const val BILLING_GRACE_PERIOD = 4
        const val REVOKED = 5
        const val ACCOUNT_NOT_FOUND = 4040001L
        const val RETRYABLE_NOT_FOUND = 4040002L
        const val ORIGINAL_TRANSACTION_ID_NOT_FOUND = 4040005L
        const val TRANSACTION_ID_NOT_FOUND = 4040010L
    }
}
