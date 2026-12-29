package com.bookk.notifications.microservice

import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.startScopedApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.api.DeleteExpiredTombstones
import com.bookk.notifications.domain.impl.di.NotificationsScope
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import library.scheduler.SchedulerConfiguration
import library.scheduler.test.registeredJobs
import library.scheduler.test.runJob
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days

internal class NotificationsJobsTest {

    private class SutFixture {
        val deleteExpiredTombstones = mockk<DeleteExpiredTombstones>()
        val scheduler = SchedulerConfiguration()

        suspend fun registerJobs(builder: ApplicationTestBuilder) {
            builder.startScopedApplication(NotificationsScope) {
                scoped { deleteExpiredTombstones }
            }.registerNotificationsJobs(scheduler)
        }
    }

    @Test
    fun `should register every notifications job with its interval`() = routeTest {
        given()
        val fixture = SutFixture()

        whenn()
        fixture.registerJobs(this)

        then()
        assertEquals(mapOf("notifications-deleteExpiredTombstones" to 1.days), fixture.scheduler.registeredJobs())
    }

    @Test
    fun `should forget expired deletions`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteExpiredTombstones.invoke() } returns Result.success(Unit)
        fixture.registerJobs(this)

        whenn()
        fixture.scheduler.runJob("notifications-deleteExpiredTombstones")

        then()
        coVerify(exactly = 1) { fixture.deleteExpiredTombstones.invoke() }
    }

    @Test
    fun `should surface a failed cleanup`() = routeTest {
        given()
        val fixture = SutFixture()
        val error = RuntimeException("cleanup failed")
        coEvery { fixture.deleteExpiredTombstones.invoke() } returns Result.failure(error)
        fixture.registerJobs(this)

        whenn()
        val result = runCatching { fixture.scheduler.runJob("notifications-deleteExpiredTombstones") }

        then()
        assertSame(error, result.exceptionOrNull())
    }
}
