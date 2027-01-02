package com.bookk.billing.domain.impl.operation

import com.apple.itunes.storekit.model.NotificationTypeV2
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.billing.domain.api.entity.SubscriptionSource
import com.bookk.billing.domain.api.operation.HandleAppStoreNotification
import com.bookk.billing.domain.api.operation.RefreshSubscription
import com.bookk.billing.domain.impl.appstore.AppStoreServers
import com.bookk.billing.domain.impl.appstore.AppStoreTestSettings
import com.bookk.billing.domain.impl.appstore.FakeAppStore
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData
import com.bookk.billing.domain.impl.appstore.SignedAppStoreData.TRANSACTION_ID
import com.bookk.core.test.CapturedLog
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

internal class HandleAppStoreNotificationImplTest {

    private class SutFixture(
        rootCertificate: ByteArray = SignedAppStoreData.ROOT_CERTIFICATE,
        isConnected: Boolean = true,
    ) {
        val servers = AppStoreServers(AppStoreTestSettings.create(), rootCertificate, FakeAppStore().httpClient)
        val refreshSubscription = mockk<RefreshSubscription> {
            coEvery { this@mockk.invoke(any(), any()) } returns Result.success(Unit)
        }
        val sut = HandleAppStoreNotificationImpl(servers.takeIf { isConnected }, refreshSubscription)

        fun verifyNothingRefreshed() {
            coVerify(exactly = 0) { refreshSubscription(any(), any()) }
        }
    }

    @Test
    fun `should refresh the subscription whatever the notification says happened`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val data = mapOf("signedTransactionInfo" to SignedAppStoreData.signTransaction())
        val types = NotificationTypeV2.entries.map { it.value } + "A_TYPE_ADDED_LATER"

        whenn()
        val results = types.map { fixture.sut(SignedAppStoreData.signNotification(it, data)) }

        then()
        assertTrue(results.all { it.isSuccess })
        coVerify(exactly = types.size) {
            fixture.refreshSubscription(SubscriptionSource.APP_STORE, SourceSubscriptionId(TRANSACTION_ID))
        }
    }

    @Test
    fun `should refresh a sandbox subscription under its own id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val sandbox = mapOf("environment" to "Sandbox")
        val data = sandbox + ("signedTransactionInfo" to SignedAppStoreData.signTransaction(sandbox))

        whenn()
        val result = fixture.sut(SignedAppStoreData.signNotification("DID_RENEW", data))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.refreshSubscription(any(), SourceSubscriptionId("sandbox:$TRANSACTION_ID"))
        }
    }

    @Test
    fun `should accept a notification that names no subscription`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(SignedAppStoreData.signNotification("TEST", data = emptyMap()))

        then()
        assertTrue(result.isSuccess)
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should log what happened without the transaction id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val data = mapOf("signedTransactionInfo" to SignedAppStoreData.signTransaction())
        val notification = SignedAppStoreData.signNotification("DID_FAIL_TO_RENEW", data, subtype = "GRACE_PERIOD")
        val log = CapturedLog(HandleAppStoreNotificationImpl::class.java.name)

        whenn()
        log.use { fixture.sut(notification) }

        then()
        assertEquals(
            listOf("App Store sent DID_FAIL_TO_RENEW GRACE_PERIOD from Production"),
            log.linesVisibleInProduction(),
        )
    }

    @Test
    fun `should refuse a notification that Apple did not sign`() = runUnitTest {
        given()
        val fixture = SutFixture(AppStoreServers.APPLE_ROOT_CERTIFICATE)
        val payloads = listOf(SignedAppStoreData.signNotification("TEST", data = emptyMap()), "not signed", "")

        whenn()
        val results = payloads.map { fixture.sut(it) }

        then()
        results.forEach { assertTrue(it.exceptionOrNull() is HandleAppStoreNotification.Error.NotificationInvalid) }
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should refuse a notification about another app`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherApps = listOf(mapOf("bundleId" to "com.example.other"), mapOf("appAppleId" to 555L))

        whenn()
        val results = otherApps.map { fixture.sut(SignedAppStoreData.signNotification("DID_RENEW", it)) }

        then()
        results.forEach { assertTrue(it.exceptionOrNull() is HandleAppStoreNotification.Error.NotificationInvalid) }
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should refuse a notification whose transaction Apple did not sign`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val data = mapOf("signedTransactionInfo" to "not signed")

        whenn()
        val result = fixture.sut(SignedAppStoreData.signNotification("DID_RENEW", data))

        then()
        assertTrue(result.exceptionOrNull() is HandleAppStoreNotification.Error.NotificationInvalid)
        fixture.verifyNothingRefreshed()
    }

    @Test
    fun `should fail so that Apple sends it again when the state can't be read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failure = RefreshSubscription.Error.StoreUnavailable()
        coEvery { fixture.refreshSubscription(any(), any()) } returns Result.failure(failure)
        val data = mapOf("signedTransactionInfo" to SignedAppStoreData.signTransaction())

        whenn()
        val result = fixture.sut(SignedAppStoreData.signNotification("DID_RENEW", data))

        then()
        assertEquals(failure, result.exceptionOrNull())
    }

    @Test
    fun `should fail while the App Store is not connected`() = runUnitTest {
        given()
        val fixture = SutFixture(isConnected = false)

        whenn()
        val result = fixture.sut(SignedAppStoreData.signNotification("TEST", data = emptyMap()))

        then()
        assertTrue(result.exceptionOrNull() is HandleAppStoreNotification.Error.StoreUnavailable)
    }
}
