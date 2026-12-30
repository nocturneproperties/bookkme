package com.bookk.billing.microservice

import com.bookk.billing.domain.api.operation.AnnounceEndedEntitlements
import com.bookk.billing.domain.api.operation.CheckOverdueSubscriptions
import com.bookk.billing.domain.api.operation.DeleteExpiredTombstones
import com.bookk.billing.domain.impl.di.BillingScope
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.startScopedApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifySequence
import io.mockk.mockk
import library.scheduler.SchedulerConfiguration
import library.scheduler.test.registeredJobs
import library.scheduler.test.runJob
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days

internal class BillingJobsTest {

    private class SutFixture {
        val checkOverdueSubscriptions = mockk<CheckOverdueSubscriptions>()
        val announceEndedEntitlements = mockk<AnnounceEndedEntitlements>()
        val deleteExpiredTombstones = mockk<DeleteExpiredTombstones>()
        val scheduler = SchedulerConfiguration()

        suspend fun registerJobs(builder: ApplicationTestBuilder) {
            builder.startScopedApplication(BillingScope) {
                scoped { checkOverdueSubscriptions }
                scoped { announceEndedEntitlements }
                scoped { deleteExpiredTombstones }
            }.registerBillingJobs(scheduler)
        }
    }

    @Test
    fun `should register the daily jobs`() = routeTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.registerJobs(this)

        then()
        assertEquals(mapOf(JOB to 1.days, TOMBSTONES_JOB to 1.days), fixture.scheduler.registeredJobs())
    }

    @Test
    fun `should ask the stores before announcing what ended`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.checkOverdueSubscriptions() } returns Result.success(Unit)
        coEvery { fixture.announceEndedEntitlements() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob(JOB)

        then()
        coVerifySequence {
            fixture.checkOverdueSubscriptions()
            fixture.announceEndedEntitlements()
        }
    }

    @Test
    fun `should announce what ended and still fail when a store can't be reached`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("store unavailable")
        coEvery { fixture.checkOverdueSubscriptions() } returns Result.failure(error)
        coEvery { fixture.announceEndedEntitlements() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob(JOB) }

        then()
        assertSame(error, result.exceptionOrNull())
        coVerify(exactly = 1) { fixture.announceEndedEntitlements() }
    }

    @Test
    fun `should surface a failed announcement`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("announcement failed")
        coEvery { fixture.checkOverdueSubscriptions() } returns Result.success(Unit)
        coEvery { fixture.announceEndedEntitlements() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob(JOB) }

        then()
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `should surface tombstones that can't be deleted`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("database down")
        coEvery { fixture.deleteExpiredTombstones() } returnsMany listOf(Result.success(Unit), Result.failure(error))
        fixture.registerJobs(this)

        whenn()
        val results = List(2) { runCatching { fixture.scheduler.runJob(TOMBSTONES_JOB) } }

        then()
        assertEquals(listOf(null, error), results.map { it.exceptionOrNull() })
    }

    private companion object {
        const val TOMBSTONES_JOB = "billing-deleteExpiredTombstones"
        const val JOB = "billing-checkOverdueSubscriptions"
    }
}
