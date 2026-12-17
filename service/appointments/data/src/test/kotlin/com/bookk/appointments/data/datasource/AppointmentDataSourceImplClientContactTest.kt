package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestServicesTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.AppointmentServicesTable
import com.bookk.appointments.data.orm.table.AppointmentTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.data.orm.table.PriceAdjustmentTable
import com.bookk.appointments.data.orm.table.SettingsTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.Appointment
import com.bookk.appointments.domain.api.entity.AppointmentHistoryFilter
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.AppointmentSettings
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.api.entity.ClientSnapshot
import com.bookk.appointments.domain.api.entity.RequestClientSnapshot
import com.bookk.appointments.domain.api.entity.StartBounds
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.pageRequest
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.test.CountingSubjectKeys
import library.encryption.test.InMemorySubjectKeys
import library.encryption.test.RecordingMissingKeys
import library.encryption.test.UnkeyedBlindIndex
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentDataSourceImplClientContactTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            SettingsTable,
            AppointmentTable,
            AppointmentServicesTable,
            PriceAdjustmentTable,
            PriceAdjustmentServicesTable,
            AppointmentRequestTable,
            AppointmentRequestServicesTable,
        )
        val subjectKeys = InMemorySubjectKeys()
        val countingKeys = CountingSubjectKeys(subjectKeys)
        val cipher = SnapshotCipher(countingKeys, UnkeyedBlindIndex(), RecordingMissingKeys())
        val sut = AppointmentDataSourceImpl(cipher)
        val requests = AppointmentRequestDataSourceImpl(InMemoryCacheClient(), cipher)
        lateinit var businessId: Uuid

        suspend fun setup(): Uuid {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction {
                AppointmentSubscriptionDataSourceImpl().attachBusiness(snapshot)
                AppointmentSettingsDataSourceImpl().create(AppointmentSettings.stub(snapshot.id))
            }
            businessId = snapshot.id
            return businessId
        }

        suspend fun book(
            client: ClientSnapshot,
            date: Instant = Instant.fromEpochMilliseconds(0),
            note: String = "Bring the red dress",
            businessId: Uuid = this.businessId,
        ): Appointment {
            val appointment = Appointment.stub(businessId = businessId, date = date)
                .copy(client = client, note = note)
            return suspendTransaction { sut.create(appointment) }
        }

        suspend fun update(clientId: Uuid, contact: ClientContact) {
            suspendTransaction { sut.updateClientContact(businessId, clientId, contact) }
        }

        suspend fun read(id: Uuid): Appointment {
            return suspendTransaction { sut.get(id) }
        }

        suspend fun storedRow(id: Uuid): ResultRow {
            return suspendTransaction { AppointmentTable.selectAll().where { AppointmentTable.id eq id }.single() }
        }

        suspend fun search(query: String): List<Uuid> {
            return suspendTransaction {
                sut.getHistoryPage(businessId, AppointmentHistoryFilter(query = query), StartBounds.OPEN, pageRequest())
            }.items.map { it.id }
        }
    }

    @Test
    fun `should replace the client's name, phone and email on every appointment, past ones included`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val client = ClientSnapshot.stub()
            val past = fixture.book(client, date = Instant.fromEpochMilliseconds(0), note = "Past note")
            val upcoming = fixture.book(client, date = Instant.fromEpochSeconds(4_000_000_000), note = "Next note")
            val contact = ClientContact.stub(fullName = "Olena Shevchenko", phone = "+380671112233", email = null)

            whenn()
            fixture.update(client.id, contact)

            then()
            listOf(past to "Past note", upcoming to "Next note").forEach { (appointment, note) ->
                val read = fixture.read(appointment.id)
                assertEquals(
                    client.copy(fullName = "Olena Shevchenko", phone = "+380671112233", email = null).copy(
                        detailsUpdatedAt = contact.updatedAt,
                    ),
                    read.client,
                )
                assertEquals(note, read.note)
            }
        }

    @Test
    fun `should let history search find the client's new name and no longer the old one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub().copy(fullName = "Olena Kovalenko")
        val booked = fixture.book(client)

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Olena Shevchenko"))

        then()
        assertEquals(listOf(booked.id), fixture.search("olena shevchenko"))
        assertEquals(emptyList<Uuid>(), fixture.search("Olena Kovalenko"))
    }

    @Test
    fun `should keep newer details when older ones arrive late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub()
        val booked = fixture.book(client)
        fixture.update(client.id, ClientContact.stub(fullName = "Newer", updatedAt = Instant.fromEpochSeconds(20)))

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Older", updatedAt = Instant.fromEpochSeconds(10)))

        then()
        val read = fixture.read(booked.id)
        assertEquals("Newer", read.client.fullName)
        assertEquals(Instant.fromEpochSeconds(20), read.client.detailsUpdatedAt)
    }

    @Test
    fun `should keep the details a booking stored when only older ones arrive`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub().copy(fullName = "Booked", detailsUpdatedAt = Instant.fromEpochSeconds(20))
        val booked = fixture.book(client)

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Older", updatedAt = Instant.fromEpochSeconds(10)))

        then()
        assertEquals(client, fixture.read(booked.id).client)
    }

    @Test
    fun `should not touch another client's or another business's appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val otherBusinessId = fixture.setup()
        fixture.setup()
        val client = ClientSnapshot.stub()
        val otherClient = fixture.book(ClientSnapshot.stub())
        val sameIdElsewhere = fixture.book(client, businessId = otherBusinessId)

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Changed"))

        then()
        assertEquals(otherClient.client, fixture.read(otherClient.id).client)
        assertEquals(sameIdElsewhere.client, fixture.read(sameIdElsewhere.id).client)
    }

    @Test
    fun `should keep an erased client's appointments erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub()
        val booked = fixture.book(client)
        suspendTransaction { fixture.sut.anonymizeClient(fixture.businessId, client.id) }

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Changed"))

        then()
        val row = fixture.storedRow(booked.id)
        assertNull(row[AppointmentTable.clientNameEncrypted])
        assertNull(row[AppointmentTable.clientNameIndex])
        assertTrue(fixture.read(booked.id).client.erased)
    }

    @Test
    fun `should store nothing for a client whose key is shredded`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = ClientSnapshot.stub()
        val booked = fixture.book(client)
        fixture.subjectKeys.shred(client.id)
        val before = fixture.storedRow(booked.id)

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Changed"))

        then()
        val after = fixture.storedRow(booked.id)
        assertArrayEquals(before[AppointmentTable.clientNameEncrypted], after[AppointmentTable.clientNameEncrypted])
        assertNull(after[AppointmentTable.clientDetailsUpdatedAt])
    }

    @Test
    fun `should create no key for a client without appointments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        fixture.update(Uuid.random(), ClientContact.stub())

        then()
        assertEquals(emptyList<Uuid>(), fixture.countingKeys.encryptorsRequested)
    }

    @Test
    fun `should give moved appointments the kept client's newest details`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val kept = ClientSnapshot.stub()
        fixture.book(kept)
        val keptContact = ClientContact.stub(fullName = "Kept Name", updatedAt = Instant.fromEpochSeconds(20))
        fixture.update(kept.id, keptContact)
        val merged = ClientSnapshot.stub().copy(fullName = "Merged Name")
        val moved = fixture.book(merged, note = "Merged note")

        whenn()
        suspendTransaction { fixture.sut.reassignClients(fixture.businessId, listOf(merged.id), kept.id) }
        fixture.update(kept.id, ClientContact.stub(fullName = "Late Older", updatedAt = Instant.fromEpochSeconds(10)))

        then()
        fixture.subjectKeys.shred(merged.id)
        val read = fixture.read(moved.id)
        assertEquals("Kept Name", read.client.fullName)
        assertEquals(keptContact.phone, read.client.phone)
        assertEquals(keptContact.updatedAt, read.client.detailsUpdatedAt)
        assertEquals("Merged note", read.note)
        assertTrue(moved.id in fixture.search("Kept Name"))
    }

    @Test
    fun `should let newer details replace a moved appointment's own when the kept client has none stamped`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val keptId = Uuid.random()
            val merged = ClientSnapshot.stub().copy(fullName = "Merged Name")
            val moved = fixture.book(merged)

            whenn()
            suspendTransaction { fixture.sut.reassignClients(fixture.businessId, listOf(merged.id), keptId) }
            fixture.update(keptId, ClientContact.stub(fullName = "Kept Name"))

            then()
            assertEquals("Kept Name", fixture.read(moved.id).client.fullName)
        }

    @Test
    fun `should copy the request's details stamp into the appointment approved from it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = RequestClientSnapshot.stub().copy(detailsUpdatedAt = Instant.fromEpochSeconds(30))
        val request = suspendTransaction {
            fixture.requests.create(AppointmentRequest.stub(businessId = fixture.businessId).copy(client = client))
        }

        whenn()
        val approved = suspendTransaction { fixture.sut.create(request) }

        then()
        assertEquals(Instant.fromEpochSeconds(30), fixture.read(approved.id).client.detailsUpdatedAt)
    }
}
