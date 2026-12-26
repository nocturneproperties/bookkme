package library.featureflag.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.mockk
import library.featureflag.FeatureFlagDataSource
import library.featureflag.FeatureFlagState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class GetAppFeatureFlagsImplTest {

    private class SutFixture {
        val featureFlagDataSource = mockk<FeatureFlagDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetAppFeatureFlagsImpl(featureFlagDataSource, transactionManager)

        init {
            transactionManager.mockTransaction()
        }
    }

    @Test
    fun `should return the flags visible to the apps`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val flags = listOf(FeatureFlagState.stub(enabled = true), FeatureFlagState.stub(name = "another"))
        coEvery { fixture.featureFlagDataSource.getVisibleToApps() } returns flags

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertEquals(flags, result.getOrNull())
    }

    @Test
    fun `should return failure when the datasource fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.featureFlagDataSource.getVisibleToApps() } throws RuntimeException("database down")

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertTrue(result.isFailure)
    }
}
