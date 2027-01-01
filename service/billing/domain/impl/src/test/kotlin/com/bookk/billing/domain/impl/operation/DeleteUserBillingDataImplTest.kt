package com.bookk.billing.domain.impl.operation

import com.bookk.billing.domain.datasource.DeletedUserDataSource
import com.bookk.billing.domain.datasource.SubscriptionDataSource
import com.bookk.billing.domain.datasource.SubscriptionOwner
import com.bookk.billing.domain.datasource.SubscriptionOwnerDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifySequence
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class DeleteUserBillingDataImplTest {

    private class SutFixture {
        val userId = Uuid.random()
        val deletedUserDataSource = mockk<DeletedUserDataSource>(relaxUnitFun = true)
        val subscriptionDataSource = mockk<SubscriptionDataSource>(relaxUnitFun = true)
        val subscriptionOwnerDataSource = mockk<SubscriptionOwnerDataSource>(relaxUnitFun = true)
        val transactionManager = mockk<TransactionManager>()
        val sut = DeleteUserBillingDataImpl(
            deletedUserDataSource,
            subscriptionDataSource,
            subscriptionOwnerDataSource,
            transactionManager,
        )

        init {
            transactionManager.mockTransaction()
        }

        fun ownerExists() {
            coEvery { subscriptionOwnerDataSource.getForUpdate(userId) } returns SubscriptionOwner.stub(userId)
        }
    }

    @Test
    fun `should delete the subscriptions and then their owner after locking them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.ownerExists()

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertTrue(result.isSuccess)
        coVerifySequence {
            fixture.deletedUserDataSource.markDeleted(fixture.userId)
            fixture.subscriptionOwnerDataSource.getForUpdate(fixture.userId)
            fixture.subscriptionDataSource.deleteAll(fixture.userId)
            fixture.subscriptionOwnerDataSource.delete(fixture.userId)
        }
    }

    @Test
    fun `should only remember the deletion of a user billing never saw`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.subscriptionOwnerDataSource.getForUpdate(fixture.userId) } returns null

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.deletedUserDataSource.markDeleted(fixture.userId) }
        coVerify(exactly = 0) { fixture.subscriptionDataSource.deleteAll(any()) }
    }

    @Test
    fun `should fail when something can't be deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val error = IllegalStateException("database down")
        fixture.ownerExists()
        coEvery { fixture.subscriptionDataSource.deleteAll(fixture.userId) } throws error

        whenn()
        val result = fixture.sut(fixture.userId)

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
