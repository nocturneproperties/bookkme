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
import io.mockk.mockk
import library.scheduler.SchedulerConfiguration
import library.scheduler.test.registeredJobs
import library.scheduler.test.runJob
import org.junit.jupiter.api.Assertions.assertEquals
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
        val expected = mapOf(CHECK_JOB to 1.days, ANNOUNCE_JOB to 1.days, TOMBSTONES_JOB to 1.days)
        assertEquals(expected, fixture.scheduler.registeredJobs())
    }

    @Test
    fun `should only ask the stores in the check job and surface its failure`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("store unavailable")
        coEvery { fixture.checkOverdueSubscriptions() } returnsMany listOf(Result.success(Unit), Result.failure(error))
        fixture.registerJobs(this)

        whenn()
        val results = List(2) { runCatching { fixture.scheduler.runJob(CHECK_JOB) } }

        then()
        assertEquals(listOf(null, error), results.map { it.exceptionOrNull() })
        coVerify(exactly = 0) { fixture.announceEndedEntitlements() }
    }

    @Test
    fun `should only announce what ended in the announcement job and surface its failure`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("announcement failed")
        coEvery { fixture.announceEndedEntitlements() } returnsMany listOf(Result.success(Unit), Result.failure(error))
        fixture.registerJobs(this)

        whenn()
        val results = List(2) { runCatching { fixture.scheduler.runJob(ANNOUNCE_JOB) } }

        then()
        assertEquals(listOf(null, error), results.map { it.exceptionOrNull() })
        coVerify(exactly = 0) { fixture.checkOverdueSubscriptions() }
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
        const val CHECK_JOB = "billing-checkOverdueSubscriptions"
        const val ANNOUNCE_JOB = "billing-announceEndedEntitlements"
        const val TOMBSTONES_JOB = "billing-deleteExpiredTombstones"
    }
}
