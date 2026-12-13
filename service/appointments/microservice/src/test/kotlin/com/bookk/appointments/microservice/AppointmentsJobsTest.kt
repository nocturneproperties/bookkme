package com.bookk.appointments.microservice

import com.bookk.appointments.domain.api.operation.DeleteExpiredRequests
import com.bookk.appointments.domain.api.operation.DeleteExpiredTombstones
import com.bookk.appointments.domain.api.operation.DeleteOutdatedRequests
import com.bookk.appointments.domain.api.operation.DeleteSentReminders
import com.bookk.appointments.domain.api.operation.MarkAppointmentsCompleted
import com.bookk.appointments.domain.api.operation.ReportOnboardingStages
import com.bookk.appointments.domain.api.operation.SendReminders
import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.startScopedApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.scheduler.SchedulerConfiguration
import library.scheduler.test.jobsWithoutSuccessLogging
import library.scheduler.test.registeredJobs
import library.scheduler.test.runJob
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

internal class AppointmentsJobsTest {

    private class SutFixture {
        val markAppointmentsCompleted = mockk<MarkAppointmentsCompleted>()
        val deleteOutdatedRequests = mockk<DeleteOutdatedRequests>()
        val deleteExpiredRequests = mockk<DeleteExpiredRequests>()
        val deleteExpiredTombstones = mockk<DeleteExpiredTombstones>()
        val reportOnboardingStages = mockk<ReportOnboardingStages>()
        val sendReminders = mockk<SendReminders>()
        val deleteSentReminders = mockk<DeleteSentReminders>()
        val scheduler = SchedulerConfiguration()

        suspend fun registerJobs(builder: ApplicationTestBuilder) {
            val application = builder.startScopedApplication(AppointmentsScope) {
                scoped { markAppointmentsCompleted }
                scoped { deleteOutdatedRequests }
                scoped { deleteExpiredRequests }
                scoped { deleteExpiredTombstones }
                scoped { reportOnboardingStages }
                scoped { sendReminders }
                scoped { deleteSentReminders }
            }
            application.registerAppointmentsJobs(scheduler)
        }
    }

    @Test
    fun `should register every appointments job with its interval`() = routeTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.registerJobs(this)

        then()
        assertEquals(
            mapOf(
                "appointments-markAppointmentsAsCompleted" to 5.minutes,
                "appointments-deleteOutdatedRequests" to 1.hours,
                "appointments-deleteExpiredRequests" to 1.days,
                "appointments-deleteExpiredTombstones" to 1.days,
                "appointments-reportOnboardingStages" to 30.minutes,
                "appointments-sendReminders" to 1.minutes,
                "appointments-deleteSentReminders" to 1.days,
            ),
            fixture.scheduler.registeredJobs(),
        )
    }

    @Test
    fun `should mark past appointments as completed`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.markAppointmentsCompleted.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-markAppointmentsAsCompleted")

        then()
        coVerify(exactly = 1) { fixture.markAppointmentsCompleted.invoke() }
    }

    @Test
    fun `should surface a failed appointment completion`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("appointment completion failed")
        coEvery { fixture.markAppointmentsCompleted.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-markAppointmentsAsCompleted") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should delete outdated appointment requests`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteOutdatedRequests.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-deleteOutdatedRequests")

        then()
        coVerify(exactly = 1) { fixture.deleteOutdatedRequests.invoke() }
    }

    @Test
    fun `should surface a failed outdated request cleanup`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("outdated request cleanup failed")
        coEvery { fixture.deleteOutdatedRequests.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-deleteOutdatedRequests") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should delete requests whose slot ended long ago`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteExpiredRequests.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-deleteExpiredRequests")

        then()
        coVerify(exactly = 1) { fixture.deleteExpiredRequests.invoke() }
    }

    @Test
    fun `should surface a failed deletion of requests whose slot ended long ago`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("deleteExpiredRequests failed")
        coEvery { fixture.deleteExpiredRequests.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-deleteExpiredRequests") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should delete expired deletion tombstones`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteExpiredTombstones.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-deleteExpiredTombstones")

        then()
        coVerify(exactly = 1) { fixture.deleteExpiredTombstones.invoke() }
    }

    @Test
    fun `should surface a failed deletion of expired deletion tombstones`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("deleteExpiredTombstones failed")
        coEvery { fixture.deleteExpiredTombstones.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-deleteExpiredTombstones") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should report how many businesses reached each appointments onboarding stage`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.reportOnboardingStages.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-reportOnboardingStages")

        then()
        coVerify(exactly = 1) { fixture.reportOnboardingStages.invoke() }
    }

    @Test
    fun `should surface a failed onboarding stage report`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("reportOnboardingStages failed")
        coEvery { fixture.reportOnboardingStages.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-reportOnboardingStages") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should send due appointment reminders`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.sendReminders.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-sendReminders")

        then()
        coVerify(exactly = 1) { fixture.sendReminders.invoke() }
    }

    @Test
    fun `should surface failed reminders`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("sendReminders failed")
        coEvery { fixture.sendReminders.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-sendReminders") }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should log only the failures of the every minute reminder job`() = routeTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.registerJobs(this)

        then()
        assertEquals(setOf("appointments-sendReminders"), fixture.scheduler.jobsWithoutSuccessLogging())
    }

    @Test
    fun `should delete reminders sent for appointments that already started`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteSentReminders.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("appointments-deleteSentReminders")

        then()
        coVerify(exactly = 1) { fixture.deleteSentReminders.invoke() }
    }

    @Test
    fun `should surface a failed deletion of sent reminders`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("deleteSentReminders failed")
        coEvery { fixture.deleteSentReminders.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("appointments-deleteSentReminders") }

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
