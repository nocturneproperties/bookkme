package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.BusinessOnboardingCounts
import com.bookk.business.domain.datasource.BusinessOnboardingDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.onboarding.OnboardingStage
import com.bookk.server.business.client.api.onboarding.OnboardingStageGauges
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class ReportOnboardingStagesImplTest {

    private class SutFixture {
        val onboardingDataSource = mockk<BusinessOnboardingDataSource>()
        val transactionManager = mockk<TransactionManager>().apply { mockTransaction() }
        val meterRegistry = SimpleMeterRegistry()
        val sut = ReportOnboardingStagesImpl(
            onboardingDataSource,
            transactionManager,
            OnboardingStageGauges(meterRegistry),
        )

        fun reported(stage: OnboardingStage): Double? {
            return meterRegistry.find(OnboardingStageGauges.METRIC)
                .tag(OnboardingStageGauges.STAGE_TAG, stage.label)
                .gauge()
                ?.value()
        }
    }

    @Test
    fun `should report the business stages counted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.onboardingDataSource.countStages() } returns BusinessOnboardingCounts.stub(
            created = 10,
            withService = 7,
            withWorkHours = 5,
            withLink = 2,
        )

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(10.0, fixture.reported(OnboardingStage.CREATED))
        assertEquals(7.0, fixture.reported(OnboardingStage.HAS_SERVICE))
        assertEquals(5.0, fixture.reported(OnboardingStage.WORK_HOURS_SET))
        assertEquals(2.0, fixture.reported(OnboardingStage.HAS_LINK))
    }

    @Test
    fun `should leave the appointments stages to the appointments service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.onboardingDataSource.countStages() } returns BusinessOnboardingCounts.stub(created = 1)

        whenn()
        fixture.sut()

        then()
        assertNull(fixture.reported(OnboardingStage.APPOINTMENTS_ENABLED))
        assertNull(fixture.reported(OnboardingStage.BOOKING_REQUESTED))
        assertNull(fixture.reported(OnboardingStage.HAS_APPOINTMENT))
    }

    @Test
    fun `should report nothing when counting fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.onboardingDataSource.countStages() } throws
            Error.UnknownError(RuntimeException("database unavailable"))

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.exceptionOrNull() is Error.UnknownError)
        assertNull(fixture.reported(OnboardingStage.CREATED))
    }
}
