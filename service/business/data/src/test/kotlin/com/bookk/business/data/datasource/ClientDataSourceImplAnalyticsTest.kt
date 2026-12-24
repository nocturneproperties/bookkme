package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessDashboardTable
import com.bookk.business.data.orm.table.BusinessDayOffTable
import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.business.data.orm.table.BusinessPermissionGrantsTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.BusinessWorkingHoursTable
import com.bookk.business.data.orm.table.ClientNameTokenTable
import com.bookk.business.data.orm.table.ClientTable
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientAnalytics
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientDataSourceImplAnalyticsTest {

    private class SutFixture {
        val db = createTestDatabase(
            BusinessTable,
            BusinessDashboardTable,
            BusinessPermissionGrantsTable,
            BusinessWorkingHoursTable,
            BusinessDayOffTable,
            BusinessExtraWorkDayTable,
            ClientTable,
            ClientNameTokenTable,
        )
        val sut = ClientDataSourceImpl(testContactCipher())
        val businessSut = BusinessDataSourceImpl()
        val periodStart: Instant = Instant.parse("2026-11-01T00:00:00Z")
        val periodEnd: Instant = Instant.parse("2026-12-01T00:00:00Z")
        val period: OpenEndRange<Instant> = periodStart..<periodEnd
        lateinit var businessId: Uuid

        suspend fun setup() {
            businessId = createBusiness()
        }

        suspend fun createBusiness(): Uuid {
            return suspendTransaction {
                businessSut.createBusiness(Uuid.random(), "Test Business", "USD", TimeZone.UTC)
            }.id
        }

        suspend fun detached(createdAt: Instant, businessId: Uuid = this.businessId): Client {
            val client = suspendTransaction { sut.createDetachedClient(businessId, Client.Detached.stub(email = null)) }
            backdate(client.id, createdAt)
            return client
        }

        suspend fun integrated(createdAt: Instant, businessId: Uuid = this.businessId): Client {
            val client = suspendTransaction {
                sut.getOrCreateIntegratedClient(businessId, Client.Integrated.stub(email = null))
            }
            backdate(client.id, createdAt)
            return client
        }

        suspend fun backdate(clientId: Uuid, createdAt: Instant) = suspendTransaction {
            ClientTable.update(where = { ClientTable.id eq clientId }) { it[ClientTable.createdAt] = createdAt }
        }

        suspend fun analytics(): ClientAnalytics {
            return suspendTransaction { sut.getClientAnalytics(businessId, period) }
        }
    }

    @Test
    fun `should count new clients of the period by source and every client by account`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        with(fixture) {
            integrated(createdAt = periodStart + 1.days)
            integrated(createdAt = periodStart + 2.days)
            detached(createdAt = periodStart + 3.days)
            integrated(createdAt = periodStart - 10.days)
            detached(createdAt = periodStart - 10.days)
            detached(createdAt = periodEnd + 1.days)
        }

        whenn()
        val analytics = fixture.analytics()

        then()
        assertEquals(ClientAnalytics(newOnline = 2, newByTeam = 1, withAccount = 3, withoutAccount = 3), analytics)
    }

    @Test
    fun `should count a client created at the period start and not one created at its end`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        with(fixture) {
            detached(createdAt = periodStart)
            detached(createdAt = periodStart - 1.milliseconds)
            integrated(createdAt = periodEnd - 1.milliseconds)
            integrated(createdAt = periodEnd)
        }

        whenn()
        val analytics = fixture.analytics()

        then()
        assertEquals(1, analytics.newByTeam)
        assertEquals(1, analytics.newOnline)
    }

    @Test
    fun `should count a detached client taken over in the period as a new online client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val takenOver = fixture.detached(createdAt = fixture.periodStart + 1.days)
        val takenOverEarlier = fixture.detached(createdAt = fixture.periodStart - 30.days)
        suspendTransaction {
            fixture.sut.takeOverClient(fixture.businessId, takenOver.id, Client.Integrated.stub(email = null))
            fixture.sut.takeOverClient(fixture.businessId, takenOverEarlier.id, Client.Integrated.stub(email = null))
        }

        whenn()
        val analytics = fixture.analytics()

        then()
        assertEquals(ClientAnalytics(newOnline = 1, newByTeam = 0, withAccount = 2, withoutAccount = 0), analytics)
    }

    @Test
    fun `should not count the clients of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = fixture.createBusiness()
        with(fixture) {
            detached(createdAt = periodStart + 1.days, businessId = otherBusinessId)
            integrated(createdAt = periodStart + 1.days, businessId = otherBusinessId)
        }

        whenn()
        val analytics = fixture.analytics()

        then()
        assertEquals(ClientAnalytics.stub(), analytics)
    }
}
