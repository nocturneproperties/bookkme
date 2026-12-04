package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AppointmentsOnboardingCounts
import com.bookk.appointments.domain.datasource.AppointmentsOnboardingDataSource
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
        val onboardingDataSource = mockk<AppointmentsOnboardingDataSource>()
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
    fun `should report the appointments stages counted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.onboardingDataSource.countStages() } returns AppointmentsOnboardingCounts.stub(
            appointmentsEnabled = 8,
            bookingRequested = 3,
            withAppointment = 4,
        )

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.isSuccess)
        assertEquals(8.0, fixture.reported(OnboardingStage.APPOINTMENTS_ENABLED))
        assertEquals(3.0, fixture.reported(OnboardingStage.BOOKING_REQUESTED))
        assertEquals(4.0, fixture.reported(OnboardingStage.HAS_APPOINTMENT))
    }

    @Test
    fun `should leave the business stages to the business service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.onboardingDataSource.countStages() } returns AppointmentsOnboardingCounts.stub()

        whenn()
        fixture.sut()

        then()
        assertNull(fixture.reported(OnboardingStage.CREATED))
        assertNull(fixture.reported(OnboardingStage.HAS_SERVICE))
        assertNull(fixture.reported(OnboardingStage.WORK_HOURS_SET))
        assertNull(fixture.reported(OnboardingStage.HAS_LINK))
    }

    @Test
    fun `should report nothing when counting fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failure = Error.UnknownError(RuntimeException("database unavailable"))
        coEvery { fixture.onboardingDataSource.countStages() } throws failure

        whenn()
        val result = fixture.sut()

        then()
        assertTrue(result.exceptionOrNull() is Error.UnknownError)
        assertNull(fixture.reported(OnboardingStage.APPOINTMENTS_ENABLED))
    }
}
