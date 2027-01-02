package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.model.Environment
import com.bookk.billing.domain.api.entity.SourceSubscriptionId
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

internal class AppStoreSubscriptionIdTest {

    @Test
    fun `should keep sandbox and production subscriptions with the same number apart`() = runUnitTest {
        given()
        val ids = listOf(Environment.PRODUCTION, Environment.SANDBOX).map { AppStoreSubscriptionId(it, "1000") }

        whenn()
        val sourceIds = ids.map { it.toSourceId() }

        then()
        assertEquals(listOf(SourceSubscriptionId("1000"), SourceSubscriptionId("sandbox:1000")), sourceIds)
        assertEquals(ids, sourceIds.map { AppStoreSubscriptionId.of(it) })
    }

    @Test
    fun `should not show the transaction id as text`() = runUnitTest {
        given()
        val id = AppStoreSubscriptionId(Environment.SANDBOX, "1000")

        whenn()
        val text = id.toString()

        then()
        assertFalse("1000" in text)
    }
}
