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
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientDataSourceImplSuspensionTest {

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

        suspend fun business(): Uuid = suspendTransaction {
            businessSut.createBusiness(Uuid.random(), "Test Business", "USD", TimeZone.UTC).id
        }

        suspend fun detached(businessId: Uuid, email: String? = null): Client = suspendTransaction {
            sut.createDetachedClient(businessId, Client.Detached.stub(email = email))
        }

        suspend fun integrated(businessId: Uuid, userId: Uuid = Uuid.random()): Client = suspendTransaction {
            sut.getOrCreateIntegratedClient(
                businessId,
                Client.Integrated.stub(userId = userId, email = "$userId@test.com"),
            )
        }

        suspend fun update(
            businessId: Uuid,
            id: Uuid,
            suspended: Boolean?,
            description: String? = null,
        ): Client = suspendTransaction {
            checkNotNull(sut.updateClient(businessId, updateModel(id, suspended, description)))
        }

        suspend fun read(businessId: Uuid, id: Uuid): Client = suspendTransaction {
            checkNotNull(sut.getClientById(businessId, id))
        }

        private fun updateModel(id: Uuid, suspended: Boolean?, description: String?): ClientUpdateModel {
            return ClientUpdateModel(
                id = id,
                name = null,
                lastName = null,
                phone = null,
                email = null,
                description = description,
                telegramUsername = null,
                suspended = suspended,
            )
        }
    }

    @Test
    fun `should create clients that are not suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()

        whenn()
        val created = listOf(fixture.detached(businessId), fixture.integrated(businessId))

        then()
        created.forEach { client ->
            assertNull(client.suspendedAt)
            assertNull(fixture.read(businessId, client.id).suspendedAt)
        }
    }

    @Test
    fun `should save and clear the suspension of a detached and an integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clients = listOf(fixture.detached(businessId), fixture.integrated(businessId))

        clients.forEach { client ->
            whenn()
            val suspended = fixture.update(businessId, client.id, suspended = true)
            val storedSuspended = fixture.read(businessId, client.id)
            val cleared = fixture.update(businessId, client.id, suspended = false)
            val storedCleared = fixture.read(businessId, client.id)

            then()
            assertNotNull(suspended.suspendedAt)
            assertEquals(suspended.suspendedAt, storedSuspended.suspendedAt)
            assertNull(cleared.suspendedAt)
            assertNull(storedCleared.suspendedAt)
        }
    }

    @Test
    fun `should keep the suspension when an update leaves it out`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val client = fixture.detached(businessId)
        val suspended = fixture.update(businessId, client.id, suspended = true)

        whenn()
        val updated = fixture.update(businessId, client.id, suspended = null, description = "Prefers mornings")

        then()
        assertNotNull(updated.suspendedAt)
        assertEquals("Prefers mornings", updated.description)
        assertEquals(suspended.suspendedAt, fixture.read(businessId, client.id).suspendedAt)
    }

    @Test
    fun `should keep the first suspension time when a suspended client is suspended again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val client = fixture.detached(businessId)
        suspendTransaction { fixture.sut.suspendClients(mapOf(client.id to EARLIER)) }

        whenn()
        val updated = fixture.update(businessId, client.id, suspended = true)

        then()
        assertEquals(EARLIER, updated.suspendedAt)
        assertEquals(EARLIER, fixture.read(businessId, client.id).suspendedAt)
    }

    @Test
    fun `should keep the details stamp when only the suspension changes`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val client = fixture.detached(businessId)

        whenn()
        val updated = fixture.update(businessId, client.id, suspended = true)

        then()
        assertEquals(client.detailsUpdatedAt, updated.detailsUpdatedAt)
    }

    @Test
    fun `should keep a detached client suspended when a user takes it over`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val detached = fixture.detached(businessId, email = "olena@test.com")
        val suspended = fixture.update(businessId, detached.id, suspended = true)
        val profile = Client.Integrated.stub(email = "olena@test.com")

        whenn()
        val takenOver = suspendTransaction { fixture.sut.takeOverClient(businessId, detached.id, profile) }

        then()
        assertNotNull(suspended.suspendedAt)
        assertEquals(suspended.suspendedAt, takenOver?.suspendedAt)
        assertEquals(suspended.suspendedAt, fixture.read(businessId, detached.id).suspendedAt)
    }

    @Test
    fun `should report since when a detached duplicate is suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val suspendingBusinessId = fixture.business()
        val otherBusinessId = fixture.business()
        listOf(suspendingBusinessId, otherBusinessId).forEach { fixture.integrated(it, userId) }
        val suspended = fixture.detached(suspendingBusinessId, email = "new@test.com")
        suspendTransaction { fixture.sut.suspendClients(mapOf(suspended.id to EARLIER)) }
        val active = fixture.detached(otherBusinessId, email = "new@test.com")

        whenn()
        val merges = suspendTransaction {
            fixture.sut.findClientMergesForUser(userId, "new@test.com", Instant.fromEpochMilliseconds(1000))
        }

        then()
        assertEquals(
            mapOf(suspended.id to EARLIER, active.id to null),
            merges.associate { it.fromClientId to it.fromClientSuspendedAt },
        )
    }

    @Test
    fun `should suspend only the given clients, keeping the earlier time of one already suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = fixture.business()
        val clients = List(4) { fixture.integrated(businessId) }
        val (active, suspendedEarlier, suspendedLater, untouched) = clients.map { it.id }
        suspendTransaction {
            fixture.sut.suspendClients(mapOf(suspendedEarlier to EARLIER, suspendedLater to LATER))
        }

        whenn()
        suspendTransaction {
            fixture.sut.suspendClients(
                mapOf(active to BETWEEN, suspendedEarlier to BETWEEN, suspendedLater to BETWEEN),
            )
        }

        then()
        assertEquals(
            listOf(BETWEEN, EARLIER, BETWEEN, null),
            listOf(active, suspendedEarlier, suspendedLater, untouched)
                .map { fixture.read(businessId, it).suspendedAt },
        )
    }

    @Test
    fun `should run no query when there are no clients to suspend`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = runCatching { fixture.sut.suspendClients(emptyMap()) }

        then()
        assertTrue(result.isSuccess)
    }

    private companion object {
        val EARLIER: Instant = Instant.fromEpochMilliseconds(1_000_000)
        val BETWEEN: Instant = Instant.fromEpochMilliseconds(2_000_000)
        val LATER: Instant = Instant.fromEpochMilliseconds(3_000_000)
    }
}
