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
import com.bookk.business.domain.api.client.entity.ClientMerge
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.business.domain.api.client.entity.ErasedClient
import com.bookk.core.data.map.toDomain
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.PageRequest
import com.bookk.core.domain.entity.pageRequest
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.TimeZone
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientDataSourceImplTest {

    private class SutFixture {
        val db =
            createTestDatabase(
                BusinessTable,
                BusinessDashboardTable,
                BusinessPermissionGrantsTable,
                BusinessWorkingHoursTable,
                BusinessDayOffTable,
                BusinessExtraWorkDayTable,
                ClientTable,
                ClientNameTokenTable,
            )
        val contactCipher = testContactCipher()
        val sut = ClientDataSourceImpl(contactCipher)
        val businessSut = BusinessDataSourceImpl()
        lateinit var businessId: Uuid

        suspend fun clients(): List<Client> {
            return suspendTransaction { sut.getClientsPage(businessId, pageRequest(PageRequest.MAX_LIMIT), null) }.items
        }

        suspend fun setup() {
            businessId = suspendTransaction {
                businessSut.createBusiness(Uuid.random(), "Test Business", "USD", TimeZone.UTC)
            }.id
        }

        suspend fun lastActivityAt(clientId: Uuid): Instant = suspendTransaction {
            ClientTable.select(ClientTable.lastActivityAt).where {
                ClientTable.id eq clientId
            }.single()[ClientTable.lastActivityAt]
        }

        suspend fun backdate(clientId: Uuid, to: Instant) = suspendTransaction {
            ClientTable.update(where = { ClientTable.id eq clientId }) { it[lastActivityAt] = to }
        }

        suspend fun hold(clientId: Uuid) = suspendTransaction {
            ClientTable.update(where = { ClientTable.id eq clientId }) { it[deletionHold] = true }
        }
    }

    @Test
    fun `should count detached and integrated clients of one business only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = null))
            fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub())
            fixture.sut.createDetachedClient(otherBusinessId, Client.Detached.stub(email = null))
        }

        whenn()
        val count = suspendTransaction { fixture.sut.countClients(fixture.businessId) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should create detached client and retrieve by business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(name = "Alice")

        whenn()
        suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val clients = fixture.clients()

        then()
        assertEquals(1, clients.size)
        assertEquals("Alice", clients.first().name)
    }

    @Test
    fun `should give detached and integrated clients their creation time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val before = Clock.System.now() - 1.seconds

        whenn()
        val created = suspendTransaction {
            listOf(
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()),
                fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub(email = null)),
            )
        }
        val listed = fixture.clients()

        then()
        assertTrue(created.all { it.createdAt!! >= before })
        assertEquals(created.associate { it.id to it.createdAt }, listed.associate { it.id to it.createdAt })
    }

    @Test
    fun `should create detached client with a description`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(description = "Prefers evening appointments")

        whenn()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }

        then()
        assertEquals("Prefers evening appointments", found!!.description)
    }

    @Test
    fun `should create detached client with no email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(email = null)

        whenn()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }

        then()
        assertNotNull(found)
        assertNull(found!!.email)
    }

    @Test
    fun `should create detached client with no phone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(phone = null)

        whenn()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }

        then()
        assertNotNull(found)
        assertNull(found!!.phone)
    }

    @Test
    fun `should return empty list when no clients exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val clients = fixture.clients()

        then()
        assertTrue(clients.isEmpty())
    }

    @Test
    fun `should retrieve client by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(name = "Erin")
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }

        then()
        assertNotNull(found)
        assertEquals("Erin", found!!.name)
    }

    @Test
    fun `should return null when client not found by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, Uuid.random()) }

        then()
        assertNull(found)
    }

    @Test
    fun `should retrieve the clients of the business by ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val erin = suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(name = "Erin", email = "erin@client.com"),
            )
        }
        val frank = suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(name = "Frank", email = "frank@client.com"),
            )
        }
        suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getClientsByIds(fixture.businessId, listOf(erin.id, frank.id, Uuid.random()))
        }

        then()
        assertEquals(setOf(erin, frank), found.toSet())
    }

    @Test
    fun `should not retrieve clients of another business by ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id

        whenn()
        val found = suspendTransaction { fixture.sut.getClientsByIds(otherBusinessId, listOf(created.id)) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should lock and return a client of the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction {
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(name = "Erin"))
            }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientForUpdate(fixture.businessId, created.id) }

        then()
        assertEquals(created, found)
    }

    @Test
    fun `should not lock a client of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id

        whenn()
        val found = suspendTransaction { fixture.sut.getClientForUpdate(otherBusinessId, created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should return null when client id belongs to a different business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val client = Client.Detached.stub()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientById(otherBusinessId, created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should delete client and return true`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }

        whenn()
        val deleted = suspendTransaction { fixture.sut.deleteClient(fixture.businessId, created.id) }
        val remaining = fixture.clients()

        then()
        assertTrue(deleted)
        assertTrue(remaining.isEmpty())
    }

    @Test
    fun `should return false when deleting non-existent client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val deleted = suspendTransaction { fixture.sut.deleteClient(fixture.businessId, Uuid.random()) }

        then()
        assertTrue(!deleted)
    }

    @Test
    fun `should update client personal info and description`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val model = ClientUpdateModel(
            id = created.id,
            name = "Grant2",
            lastName = "Hill2",
            phone = "+7778889998",
            email = "grant2@test.com",
            description = "Allergic to nut-based products",
            telegramUsername = null,
            suspended = null,
        )

        whenn()
        val updated = suspendTransaction { fixture.sut.updateClient(fixture.businessId, model) }

        then()
        assertNotNull(updated)
        assertEquals("Grant2", updated!!.name)
        assertEquals("Hill2", updated.lastName)
        assertEquals("+7778889998", updated.phone)
        assertEquals("grant2@test.com", updated.email)
        assertEquals("Allergic to nut-based products", updated.description)
    }

    @Test
    fun `should leave fields absent from the update model unchanged`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = Client.Detached.stub(description = "Old notes")
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val model = ClientUpdateModel(
            id = created.id,
            name = null,
            lastName = null,
            phone = null,
            email = null,
            description = "New notes",
            telegramUsername = null,
            suspended = null,
        )

        whenn()
        val updated = suspendTransaction { fixture.sut.updateClient(fixture.businessId, model) }

        then()
        assertNotNull(updated)
        assertEquals(client.name, updated!!.name)
        assertEquals(client.phone, updated.phone)
        assertEquals("New notes", updated.description)
    }

    @Test
    fun `should return null when updating a client that does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val model =
            ClientUpdateModel(
                id = Uuid.random(),
                name = null,
                lastName = null,
                phone = null,
                email = null,
                description = "notes",
                telegramUsername = null,
                suspended = null,
            )

        whenn()
        val updated = suspendTransaction { fixture.sut.updateClient(fixture.businessId, model) }

        then()
        assertNull(updated)
    }

    @Test
    fun `should not update client when it belongs to a different business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val client = Client.Detached.stub()
        val created = suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, client) }
        val model =
            ClientUpdateModel(
                id = created.id,
                name = null,
                lastName = null,
                phone = null,
                email = null,
                description = "notes",
                telegramUsername = null,
                suspended = null,
            )

        whenn()
        val updated = suspendTransaction { fixture.sut.updateClient(otherBusinessId, model) }
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }

        then()
        assertNull(updated)
        assertNull(found!!.description)
    }

    @Test
    fun `should update integrated client fields by user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        val updated = suspendTransaction {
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
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }

        then()
        assertEquals(1, updated.size)
        assertNotNull(found)
        assertTrue(found is Client.Integrated)
        assertEquals("New", found!!.name)
        assertEquals("Surname", found.lastName)
        assertEquals("new@test.com", found.email)
        assertEquals(userId, (found as Client.Integrated).userId)
    }

    @Test
    fun `should update the client phone when the profile supplies one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "New",
                "Surname",
                "new@test.com",
                "+2222222222",
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("+2222222222", found!!.phone)
    }

    @Test
    fun `should sync a profile phone that a detached client of the business already holds`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(phone = "+1111", userId = userId),
            )
        }
        val detached =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+2222", email = null),
                )
            }

        whenn()
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "New",
                "Surname",
                "new@test.com",
                "+2222",
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("+2222", found!!.phone)
        assertEquals("+2222", suspendTransaction { fixture.sut.getClientById(fixture.businessId, detached.id) }!!.phone)
    }

    @Test
    fun `should keep the client phone when the profile has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        suspendTransaction {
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
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals(client.phone, found!!.phone)
        assertEquals("New", found.name)
    }

    @Test
    fun `should ignore a profile update older than the one already applied`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }
        val newer = Instant.fromEpochMilliseconds(2000)
        val older = Instant.fromEpochMilliseconds(1000)
        suspendTransaction {
            fixture.sut.updateIntegratedClients(userId, "Newer", "Surname", "newer@test.com", null, null, newer)
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateIntegratedClients(userId, "Older", "Surname", "older@test.com", null, null, older)
        }
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }

        then()
        assertEquals(0, updated.size)
        assertEquals("Newer", found!!.name)
        assertEquals("newer@test.com", found.email)
    }

    @Test
    fun `should apply a profile update newer than the one already applied`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "First",
                "Surname",
                "first@test.com",
                null,
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "Second",
                "Surname",
                "second@test.com",
                null,
                null,
                Instant.fromEpochMilliseconds(2000),
            )
        }
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }

        then()
        assertEquals(1, updated.size)
        assertEquals("Second", found!!.name)
    }

    @Test
    fun `should not update detached clients when updating by user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached =
            suspendTransaction {
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(name = "Keep"))
            }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateIntegratedClients(
                Uuid.random(),
                "New",
                "Surname",
                "new@test.com",
                null,
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, detached.id) }

        then()
        assertEquals(0, updated.size)
        assertNotNull(found)
        assertEquals("Keep", found!!.name)
    }

    @Test
    fun `should give the client rows of the user in every business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val first = suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub(userId = userId))
        }
        val second = suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(otherBusinessId, Client.Integrated.stub(userId = userId))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientsOfUserForUpdate(userId) }

        then()
        assertEquals(
            setOf(ErasedClient(fixture.businessId, first.id), ErasedClient(otherBusinessId, second.id)),
            found.toSet(),
        )
    }

    @Test
    fun `should give no client rows of other users or of detached clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub()) }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+10000000001", email = "detached@client.com"),
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientsOfUserForUpdate(Uuid.random()) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should give the client ids of the given businesses only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val own = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "a@test.com"))
        }
        suspendTransaction {
            fixture.sut.createDetachedClient(otherBusinessId, Client.Detached.stub(email = "b@test.com"))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientIdsOfBusinessesForUpdate(listOf(fixture.businessId)) }

        then()
        assertEquals(setOf(own.id), found)
    }

    @Test
    fun `should delete the given clients and keep the others`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val deleted = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "a@test.com"))
        }
        val kept = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "b@test.com"))
        }

        whenn()
        suspendTransaction { fixture.sut.deleteClients(listOf(deleted.id)) }

        then()
        assertNull(suspendTransaction { fixture.sut.getClientById(fixture.businessId, deleted.id) })
        assertNotNull(suspendTransaction { fixture.sut.getClientById(fixture.businessId, kept.id) })
    }

    @Test
    fun `should return client by user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(name = "Grace", userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }

        then()
        assertNotNull(found)
        assertEquals("Grace", found!!.name)
    }

    @Test
    fun `should return null when no client exists for user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, Uuid.random()) }

        then()
        assertNull(found)
    }

    @Test
    fun `should return null when the client for user id belongs to a different business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val client = Client.Integrated.stub(userId = userId)
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(otherBusinessId, client) }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }

        then()
        assertNull(found)
    }

    @Test
    fun `should create a new integrated client when none exists for user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(name = "Henry", userId = userId)

        whenn()
        val result = suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        then()
        assertTrue(result is Client.Integrated)
        assertEquals(userId, (result as Client.Integrated).userId)
        assertEquals("Henry", result.name)
        val clients = fixture.clients()
        assertEquals(1, clients.size)
    }

    @Test
    fun `should store the Telegram username of a new integrated client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId, telegramUsername = "henry_t")

        whenn()
        val created = suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        then()
        assertEquals("henry_t", (created as Client.Integrated).telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("henry_t", (found as Client.Integrated).telegramUsername)
    }

    @Test
    fun `should sync a changed Telegram username to the user's clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId, email = "henry@test.com", telegramUsername = "henry_t")
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                name = client.name,
                lastName = client.lastName,
                email = "henry@test.com",
                phone = null,
                telegramUsername = "henry_renamed",
                updatedAt = Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("henry_renamed", (found as Client.Integrated).telegramUsername)
    }

    @Test
    fun `should clear the Telegram username the user removed from their clients`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = Client.Integrated.stub(userId = userId, email = "henry@test.com", telegramUsername = "henry_t")
        suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, client) }

        whenn()
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                name = client.name,
                lastName = client.lastName,
                email = "henry@test.com",
                phone = null,
                telegramUsername = null,
                updatedAt = Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertNull((found as Client.Integrated).telegramUsername)
    }

    @Test
    fun `should keep the Telegram username when staff edit the client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val client = suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(userId = userId, telegramUsername = "henry_t"),
            )
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateClient(
                fixture.businessId,
                ClientUpdateModel(
                    id = client.id,
                    name = null,
                    lastName = null,
                    phone = null,
                    email = null,
                    description = "Prefers mornings",
                    telegramUsername = null,
                    suspended = null,
                ),
            )
        }

        then()
        assertEquals("henry_t", (updated as Client.Integrated).telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("henry_t", (found as Client.Integrated).telegramUsername)
    }

    @Test
    fun `should give a detached client taken over by a Telegram user their username`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "user@client.com"))
        }
        val userId = Uuid.random()
        val profile = Client.Integrated.stub(email = "user@client.com", userId = userId, telegramUsername = "user_t")

        whenn()
        val taken = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, detached.id, profile) }

        then()
        assertEquals("user_t", (taken as Client.Integrated).telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals("user_t", (found as Client.Integrated).telegramUsername)
    }

    @Test
    fun `should return the existing integrated client when one already exists for user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val existing = Client.Integrated.stub(name = "Iris", userId = userId)
        val created = suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, existing) }
        val attempt = Client.Integrated.stub(name = "Different", userId = userId)

        whenn()
        val result = suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, attempt) }

        then()
        assertEquals(created.id, result.id)
        assertEquals("Iris", result.name)
        val clients = fixture.clients()
        assertEquals(1, clients.size)
    }

    @Test
    fun `should allow a second client with the same phone in one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+1555", email = "first@client.com"),
            )
        }

        whenn()
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+1555", email = "second@client.com"),
            )
        }

        then()
        val phones = fixture.clients().map { it.phone }
        assertEquals(listOf("+1555", "+1555"), phones)
    }

    @Test
    fun `should reject a second client with the same email in one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+1111", email = "same@client.com"),
            )
        }

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+2222", email = "same@client.com"),
                )
            }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should create an integrated client whose phone a detached client already holds`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+1555", email = null),
                )
            }

        whenn()
        val integrated = suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(phone = "+1555", email = "user@client.com"),
            )
        }

        then()
        val stored = fixture.clients()
        assertEquals(setOf(detached.id, integrated.id), stored.map { it.id }.toSet())
    }

    @Test
    fun `should allow the same phone and email in different businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }

        whenn()
        val result = runCatching {
            suspendTransaction { fixture.sut.createDetachedClient(otherBusinessId, Client.Detached.stub()) }
        }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should allow several clients without a phone or without an email in one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = null, email = "a@client.com"),
                )
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = null, email = "b@client.com"),
                )
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+1111", email = null),
                )
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+2222", email = null),
                )
            }
        }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should find clients of the business holding any of the given emails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val detached =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = null, email = "first@client.com"),
                )
            }
        val integrated =
            suspendTransaction {
                fixture.sut.getOrCreateIntegratedClient(
                    fixture.businessId,
                    Client.Integrated.stub(phone = null, email = "match@client.com"),
                )
            }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+1111", email = "other@client.com"),
            )
        }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                otherBusinessId,
                Client.Detached.stub(phone = "+1111", email = "match@client.com"),
            )
        }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getClientsByEmails(
                fixture.businessId,
                listOf("first@client.com", "match@client.com", "missing@client.com"),
            )
        }

        then()
        assertEquals(setOf(detached.id, integrated.id), found.map { it.id }.toSet())
    }

    @Test
    fun `should find no clients when no emails are given`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }

        whenn()
        val found = suspendTransaction { fixture.sut.getClientsByEmails(fixture.businessId, emptyList()) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should create detached clients in one batch`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clients = listOf(
            Client.Detached.stub(name = "Ann", phone = "+1111", email = null, description = "Regular"),
            Client.Detached.stub(name = "Ben", phone = null, email = "ben@client.com"),
        )

        whenn()
        val created = suspendTransaction { fixture.sut.createDetachedClients(fixture.businessId, clients) }

        then()
        assertEquals(listOf("Ann", "Ben"), created.map { it.name })
        val stored = fixture.clients()
        assertEquals(created.map { it.id }.toSet(), stored.map { it.id }.toSet())
        assertEquals("Regular", stored.single { it.name == "Ann" }.description)
        assertTrue(stored.all { it is Client.Detached })
    }

    @Test
    fun `should reject a batch that repeats an email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clients = listOf(
            Client.Detached.stub(phone = "+1111", email = "same@client.com"),
            Client.Detached.stub(phone = "+2222", email = "same@client.com"),
        )

        whenn()
        val result =
            runCatching { suspendTransaction { fixture.sut.createDetachedClients(fixture.businessId, clients) } }

        then()
        assertTrue(result.exceptionOrNull() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should take over a detached client keeping its id and description`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached = suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(name = "Old", phone = "+1111", email = null, description = "Allergic to latex"),
            )
        }
        val userId = Uuid.random()
        val profile = Client.Integrated.stub(
            name = "New",
            lastName = "Name",
            phone = "+1111",
            email = "user@client.com",
            userId = userId,
        )

        whenn()
        val taken = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, detached.id, profile) }

        then()
        val stored = suspendTransaction { fixture.sut.getClientByUserId(fixture.businessId, userId) }
        assertEquals(detached.id, taken?.id)
        assertEquals(detached.id, stored?.id)
        assertEquals("New", stored?.name)
        assertEquals("Name", stored?.lastName)
        assertEquals("user@client.com", stored?.email)
        assertEquals("Allergic to latex", stored?.description)
    }

    @Test
    fun `should keep the detached phone when the taking over profile has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached = suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+1111", email = "user@client.com"),
            )
        }
        val profile = Client.Integrated.stub(phone = null, email = "user@client.com")

        whenn()
        val taken = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, detached.id, profile) }

        then()
        assertEquals("+1111", taken?.phone)
    }

    @Test
    fun `should not take over a client of another business or an integrated one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val foreign = suspendTransaction { fixture.sut.createDetachedClient(otherBusinessId, Client.Detached.stub()) }
        val integrated =
            suspendTransaction { fixture.sut.getOrCreateIntegratedClient(fixture.businessId, Client.Integrated.stub()) }
        val profile = Client.Integrated.stub(phone = null, email = "taker@client.com")

        whenn()
        val takenForeign = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, foreign.id, profile) }
        val takenIntegrated =
            suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, integrated.id, profile) }

        then()
        assertNull(takenForeign)
        assertNull(takenIntegrated)
    }

    @Test
    fun `should find detached clients holding the user's new email where the user is integrated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        val userId = Uuid.random()
        val integrated = suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(phone = "+1000", email = "old@client.com", userId = userId),
            )
        }
        val byEmail =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = null, email = "new@client.com"),
                )
            }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                otherBusinessId,
                Client.Detached.stub(phone = null, email = "new@client.com"),
            )
        }

        whenn()
        val merges = suspendTransaction {
            fixture.sut.findClientMergesForUser(
                userId,
                email = "new@client.com",
                updatedAt = Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        assertEquals(
            listOf(ClientMerge(fixture.businessId, byEmail.id, integrated.id, fromClientSuspendedAt = null)),
            merges,
        )
    }

    @Test
    fun `should not merge a detached client that shares only the user's phone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(phone = "+2000", email = "old@client.com", userId = userId),
            )
        }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = "+2000", email = "someone@client.com"),
            )
        }

        whenn()
        val merges = suspendTransaction {
            fixture.sut.findClientMergesForUser(
                userId,
                email = "new@client.com",
                updatedAt = Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        assertTrue(merges.isEmpty())
    }

    @Test
    fun `should not merge for a profile update older than the one already applied`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.getOrCreateIntegratedClient(
                fixture.businessId,
                Client.Integrated.stub(phone = "+1000", email = "user@client.com", userId = userId),
            )
        }
        suspendTransaction {
            fixture.sut.updateIntegratedClients(
                userId,
                "Name",
                "Last",
                "user@client.com",
                "+1000",
                null,
                Instant.fromEpochMilliseconds(2000),
            )
        }
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = null, email = "new@client.com"),
            )
        }

        whenn()
        val merges = suspendTransaction {
            fixture.sut.findClientMergesForUser(
                userId,
                email = "new@client.com",
                updatedAt = Instant.fromEpochMilliseconds(1000),
            )
        }

        then()
        assertTrue(merges.isEmpty())
    }

    @Test
    fun `should reject updating a client to the email of another client in the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(phone = null, email = "taken@client.com"),
            )
        }
        val other =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = null, email = "other@client.com"),
                )
            }

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.updateClient(
                    fixture.businessId,
                    ClientUpdateModel(
                        id = other.id,
                        name = null,
                        lastName = null,
                        phone = null,
                        email = "taken@client.com",
                        description = null,
                        telegramUsername = null,
                        suspended = null,
                    ),
                )
            }
        }

        then()
        assertTrue(result.exceptionOrNull()?.toDomain() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should allow updating a client with its own phone and email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+1111", email = "own@client.com"),
                )
            }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateClient(
                fixture.businessId,
                ClientUpdateModel(
                    id = client.id,
                    name = null,
                    lastName = null,
                    phone = "+1111",
                    email = "own@client.com",
                    description = "notes",
                    telegramUsername = null,
                    suspended = null,
                ),
            )
        }

        then()
        assertEquals("notes", updated?.description)
    }

    @Test
    fun `should count a new client as active from the moment it is created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val before = Clock.System.now()

        whenn()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }

        then()
        assertTrue(fixture.lastActivityAt(created.id) >= before)
    }

    @Test
    fun `should count editing a client as activity`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        fixture.backdate(created.id, Instant.fromEpochMilliseconds(0))
        val model =
            ClientUpdateModel(
                id = created.id,
                name = null,
                lastName = null,
                phone = null,
                email = null,
                description = "notes",
                telegramUsername = null,
                suspended = null,
            )

        whenn()
        suspendTransaction { fixture.sut.updateClient(fixture.businessId, model) }

        then()
        assertTrue(fixture.lastActivityAt(created.id) > Instant.fromEpochMilliseconds(0))
    }

    @Test
    fun `should count taking over a client as activity`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached =
            suspendTransaction {
                fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(email = "taken@test.com"))
            }
        fixture.backdate(detached.id, Instant.fromEpochMilliseconds(0))

        whenn()
        suspendTransaction {
            fixture.sut.takeOverClient(fixture.businessId, detached.id, Client.Integrated.stub(userId = Uuid.random()))
        }

        then()
        assertTrue(fixture.lastActivityAt(detached.id) > Instant.fromEpochMilliseconds(0))
    }

    @Test
    fun `should move the client's activity to the end of a later visit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        val visitEnd = Clock.System.now() + 30.days

        whenn()
        suspendTransaction { fixture.sut.recordVisit(fixture.businessId, created.id, visitEnd) }

        then()
        assertEquals(visitEnd, fixture.lastActivityAt(created.id))
    }

    @Test
    fun `should not move the client's activity back to an earlier visit`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        val laterVisitEnd = Clock.System.now() + 30.days
        suspendTransaction { fixture.sut.recordVisit(fixture.businessId, created.id, laterVisitEnd) }

        whenn()
        suspendTransaction { fixture.sut.recordVisit(fixture.businessId, created.id, Clock.System.now() + 1.days) }

        then()
        assertEquals(laterVisitEnd, fixture.lastActivityAt(created.id))
    }

    @Test
    fun `should not record a visit on another business's client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        val activityBefore = fixture.lastActivityAt(created.id)

        whenn()
        suspendTransaction { fixture.sut.recordVisit(Uuid.random(), created.id, Clock.System.now() + 30.days) }

        then()
        assertEquals(activityBefore, fixture.lastActivityAt(created.id))
    }

    @Test
    fun `should give the business's clients inactive since the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val inactive =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+10000000001", email = "a@test.com"),
                )
            }
        val active =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+10000000002", email = "b@test.com"),
                )
            }
        fixture.backdate(inactive.id, Instant.fromEpochMilliseconds(0))

        whenn()
        val deleted = suspendTransaction {
            fixture.sut.getInactiveClientIdsForUpdate(
                fixture.businessId,
                inactiveSince =
                Clock.System.now() - 1.days,
            )
        }

        then()
        assertEquals(listOf(inactive.id), deleted)
    }

    @Test
    fun `should keep a client whose booked visit ends after the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        fixture.backdate(created.id, Instant.fromEpochMilliseconds(0))
        suspendTransaction { fixture.sut.recordVisit(fixture.businessId, created.id, Clock.System.now() + 30.days) }

        whenn()
        val deleted = suspendTransaction {
            fixture.sut.getInactiveClientIdsForUpdate(
                fixture.businessId,
                inactiveSince =
                Clock.System.now() + 1.days,
            )
        }

        then()
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `should keep an inactive client whose deletion is on hold`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val held =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+10000000001", email = "a@test.com"),
                )
            }
        val inactive =
            suspendTransaction {
                fixture.sut.createDetachedClient(
                    fixture.businessId,
                    Client.Detached.stub(phone = "+10000000002", email = "b@test.com"),
                )
            }
        fixture.backdate(held.id, Instant.fromEpochMilliseconds(0))
        fixture.backdate(inactive.id, Instant.fromEpochMilliseconds(0))
        fixture.hold(held.id)

        whenn()
        val deleted = suspendTransaction {
            fixture.sut.getInactiveClientIdsForUpdate(
                fixture.businessId,
                inactiveSince =
                Clock.System.now() - 1.days,
            )
        }

        then()
        assertEquals(listOf(inactive.id), deleted)
    }

    @Test
    fun `should not give inactive clients of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created =
            suspendTransaction { fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub()) }
        fixture.backdate(created.id, Instant.fromEpochMilliseconds(0))

        whenn()
        val deleted =
            suspendTransaction {
                fixture.sut.getInactiveClientIdsForUpdate(Uuid.random(), inactiveSince = Clock.System.now())
            }

        then()
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `should store the Telegram username staff give a detached client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub(telegramUsername = "jane_doe"))
        }

        then()
        assertEquals("jane_doe", created.telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }
        assertEquals("jane_doe", found?.telegramUsername)
    }

    @Test
    fun `should store the Telegram usernames of detached clients created in one batch`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val clients = listOf(
            Client.Detached.stub(name = "Ann", phone = "+1111", email = null, telegramUsername = "ann_lee"),
            Client.Detached.stub(name = "Ben", phone = "+2222", email = null),
        )

        whenn()
        suspendTransaction { fixture.sut.createDetachedClients(fixture.businessId, clients) }

        then()
        val stored = fixture.clients().associate { it.name to it.telegramUsername }
        assertEquals(mapOf("Ann" to "ann_lee", "Ben" to null), stored)
    }

    @Test
    fun `should set, keep and clear the Telegram username of a detached client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createDetachedClient(fixture.businessId, Client.Detached.stub())
        }
        val edit = ClientUpdateModel(
            id = created.id,
            name = null,
            lastName = null,
            phone = null,
            email = null,
            description = null,
            telegramUsername = null,
            suspended = null,
        )

        whenn()
        val set = suspendTransaction {
            fixture.sut.updateClient(fixture.businessId, edit.copy(telegramUsername = "jane_doe"))
        }
        val kept = suspendTransaction {
            fixture.sut.updateClient(fixture.businessId, edit.copy(description = "Prefers mornings"))
        }
        val cleared = suspendTransaction {
            fixture.sut.updateClient(fixture.businessId, edit.copy(telegramUsername = ""))
        }

        then()
        assertEquals("jane_doe", set?.telegramUsername)
        assertEquals("jane_doe", kept?.telegramUsername)
        assertNull(cleared?.telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, created.id) }
        assertNull(found?.telegramUsername)
    }

    @Test
    fun `should replace the staff given Telegram username with the profile's when taking over`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val detached = suspendTransaction {
            fixture.sut.createDetachedClient(
                fixture.businessId,
                Client.Detached.stub(email = "user@client.com", telegramUsername = "typed_by_staff"),
            )
        }
        val profile = Client.Integrated.stub(email = "user@client.com", telegramUsername = null)

        whenn()
        val taken = suspendTransaction { fixture.sut.takeOverClient(fixture.businessId, detached.id, profile) }

        then()
        assertNull(taken?.telegramUsername)
        val found = suspendTransaction { fixture.sut.getClientById(fixture.businessId, detached.id) }
        assertNull(found?.telegramUsername)
    }
}
