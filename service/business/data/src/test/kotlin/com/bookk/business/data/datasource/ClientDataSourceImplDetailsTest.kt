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
import com.bookk.business.domain.api.client.entity.ClientDetailsChange
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientDataSourceImplDetailsTest {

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
        lateinit var businessId: Uuid

        suspend fun setup() {
            businessId = suspendTransaction {
                businessSut.createBusiness(Uuid.random(), "Test Business", "USD", TimeZone.UTC)
            }.id
        }

        suspend fun backdateDetails(clientId: Uuid) = suspendTransaction {
            ClientTable.update(where = { ClientTable.id eq clientId }) { it[detailsUpdatedAt] = LONG_AGO }
        }

        suspend fun read(clientId: Uuid): Client {
            return checkNotNull(suspendTransaction { sut.getClientById(businessId, clientId) })
        }

        fun updateModel(
            id: Uuid,
            name: String? = null,
            phone: String? = null,
            description: String? = null,
            telegramUsername: String? = null,
            suspended: Boolean? = null,
        ): ClientUpdateModel {
            return ClientUpdateModel(
                id = id,
                name = name,
                lastName = null,
                phone = phone,
                email = null,
                description = description,
                telegramUsername = telegramUsername,
                suspended = suspended,
            )
        }
    }

    @Test
    fun `should stamp a created client's details with its creation time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction {
            listOf(
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()),
                fixture.sut.createDetachedClients(
                    fixture.businessId,
                    listOf(Client.Detached.stub(email = null)),
                ).single(),
                fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub(email = null)),
            )
        }

        then()
        created.forEach { client ->
            assertNotNull(client.detailsUpdatedAt)
            assertEquals(client.createdAt, client.detailsUpdatedAt)
            assertEquals(client.createdAt, fixture.read(client.id).detailsUpdatedAt)
        }
    }

    @Test
    fun `should move the details stamp forward when staff change a client's phone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        fixture.backdateDetails(client.id)

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateClient(fixture.businessId, fixture.updateModel(client.id, phone = "+380671112233"))
        }

        then()
        val stamp = checkNotNull(updated?.detailsUpdatedAt)
        assertTrue(stamp > LONG_AGO)
        assertEquals(stamp, fixture.read(client.id).detailsUpdatedAt)
    }

    @Test
    fun `should keep the details stamp when staff change only the description or Telegram username`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val client = suspendTransaction {
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub())
            }
            fixture.backdateDetails(client.id)
            val model = fixture.updateModel(client.id, description = "Prefers mornings", telegramUsername = "olena_k")

            whenn()
            val updated = suspendTransaction { fixture.sut.updateClient(fixture.businessId, model) }

            then()
            assertEquals(LONG_AGO, updated?.detailsUpdatedAt)
            assertEquals(LONG_AGO, fixture.read(client.id).detailsUpdatedAt)
        }

    @Test
    fun `should keep the details stamp when staff send the same name again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(name = "Olena"))
        }
        fixture.backdateDetails(client.id)

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateClient(fixture.businessId, fixture.updateModel(client.id, name = "Olena"))
        }

        then()
        assertEquals(LONG_AGO, updated?.detailsUpdatedAt)
    }

    @Test
    fun `should report every integrated client whose details a profile sync changed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        val userId = Uuid.random()
        val clients = suspendTransaction {
            listOf(fixture.businessId, otherBusinessId).map { businessId ->
                businessId to fixture.sut.getOrCreateIntegratedClient(
                    businessId,
                    Client.Integrated.stub(userId = userId, email = "old@test.com"),
                )
            }
        }
        clients.forEach { (_, client) -> fixture.backdateDetails(client.id) }

        whenn()
        val changes = suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "New",
                "Surname",
                "new@test.com",
                null,
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        assertEquals(
            clients.map { (businessId, client) -> businessId to client.id }.toSet(),
            changes.map { it.businessId to it.client.id }.toSet(),
        )
        changes.forEach { change ->
            assertEquals("New", change.client.name)
            assertEquals("new@test.com", change.client.email)
            assertEquals(userId, change.client.userId)
            assertTrue(checkNotNull(change.client.detailsUpdatedAt) > LONG_AGO)
        }
    }

    @Test
    fun `should report no change when a profile sync changes only the Telegram username`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId, name = "Olena", lastName = "K", email = "o@test.com")
        val created = suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }
        fixture.backdateDetails(created.id)

        whenn()
        val changes: List<ClientDetailsChange> = suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "Olena",
                "K",
                "o@test.com",
                null,
                "olena_k",
                Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        assertEquals(emptyList<ClientDetailsChange>(), changes)
        assertEquals(LONG_AGO, fixture.read(created.id).detailsUpdatedAt)
    }

    @Test
    fun `should stamp the details of a taken over client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "olena@test.com"))
        }
        fixture.backdateDetails(detached.id)
        val profile = Client.Integrated.stub(name = "Olena", email = "olena@test.com")

        whenn()
        val takenOver = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, detached.id, profile) }

        then()
        val stamp = checkNotNull(takenOver?.detailsUpdatedAt)
        assertTrue(stamp > LONG_AGO)
        assertEquals(stamp, fixture.read(detached.id).detailsUpdatedAt)
    }

    private companion object {
        val LONG_AGO: Instant = Instant.fromEpochMilliseconds(1_000_000)
    }
}
