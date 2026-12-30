package com.bookk.billing.data.datasource

import com.bookk.billing.data.orm.table.SubscriptionOwnerTable
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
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
}
