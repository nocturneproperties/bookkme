package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.AppointmentBusinessTable
import com.bookk.appointments.data.orm.table.AppointmentRequestServicesTable
import com.bookk.appointments.data.orm.table.AppointmentRequestTable
import com.bookk.appointments.data.orm.table.DayOffsTable
import com.bookk.appointments.data.orm.table.ExtraWorkDaysTable
import com.bookk.appointments.data.orm.table.WorkingHoursTable
import com.bookk.appointments.domain.api.entity.AppointmentRequest
import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.appointments.domain.api.entity.RequestClientSnapshot
import com.bookk.core.data.cache.test.InMemoryCacheClient
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.encryption.test.CountingSubjectKeys
import library.encryption.test.InMemorySubjectKeys
import library.encryption.test.RecordingMissingKeys
import library.encryption.test.UnkeyedBlindIndex
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentRequestDataSourceImplClientContactTest {

    private class SutFixture {
        val db = createTestDatabase(
            AppointmentBusinessTable,
            WorkingHoursTable,
            DayOffsTable,
            ExtraWorkDaysTable,
            AppointmentRequestTable,
            AppointmentRequestServicesTable,
        )
        val subjectKeys = InMemorySubjectKeys()
        val countingKeys = CountingSubjectKeys(subjectKeys)
        val sut = AppointmentRequestDataSourceImpl(
            InMemoryCacheClient(),
            SnapshotCipher(countingKeys, UnkeyedBlindIndex(), RecordingMissingKeys()),
        )
        lateinit var businessId: Uuid

        suspend fun setup() {
            val snapshot = BusinessSnapshot.stub()
            suspendTransaction { AppointmentSubscriptionDataSourceImpl().attachBusiness(snapshot) }
            businessId = snapshot.id
        }

        suspend fun request(client: RequestClientSnapshot, note: String = "Short hair"): AppointmentRequest {
            val request = AppointmentRequest.stub(businessId = businessId).copy(client = client, note = note)
            return suspendTransaction { sut.create(request) }
        }

        suspend fun update(clientId: Uuid, contact: ClientContact) {
            suspendTransaction { sut.updateClientContact(businessId, clientId, contact) }
        }

        suspend fun read(id: Uuid): AppointmentRequest {
            return checkNotNull(suspendTransaction { sut.get(id) })
        }
    }

    @Test
    fun `should replace the client's name, phone and email on every request of the client`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = RequestClientSnapshot.stub()
        val first = fixture.request(client, note = "First")
        val second = fixture.request(client, note = "Second")
        val contact = ClientContact.stub(fullName = "Olena Shevchenko", phone = null, email = "new@example.com")

        whenn()
        fixture.update(client.id, contact)

        then()
        listOf(first to "First", second to "Second").forEach { (request, note) ->
            val read = fixture.read(request.id)
            assertEquals(
                client.copy(
                    fullName = "Olena Shevchenko",
                    phone = null,
                    email = "new@example.com",
                    detailsUpdatedAt = contact.updatedAt,
                ),
                read.client,
            )
            assertEquals(note, read.note)
        }
    }

    @Test
    fun `should keep a request's newer details when older ones arrive late`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = RequestClientSnapshot.stub().copy(
            fullName = "Booked",
            detailsUpdatedAt = Instant.fromEpochSeconds(20),
        )
        val request = fixture.request(client)

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Older", updatedAt = Instant.fromEpochSeconds(10)))

        then()
        assertEquals(client, fixture.read(request.id).client)
    }

    @Test
    fun `should keep a request erased before the update erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val client = RequestClientSnapshot.stub()
        val request = fixture.request(client)
        suspendTransaction {
            AppointmentRequestTable.update(where = { AppointmentRequestTable.id eq request.id }) {
                it[clientNameEncrypted] = null
                it[clientPhoneEncrypted] = null
                it[clientEmailEncrypted] = null
                it[noteEncrypted] = null
            }
        }

        whenn()
        fixture.update(client.id, ClientContact.stub(fullName = "Changed"))

        then()
        assertTrue(fixture.read(request.id).client.erased)
    }

    @Test
    fun `should create no key for a client without requests`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        fixture.update(Uuid.random(), ClientContact.stub())

        then()
        assertEquals(emptyList<Uuid>(), fixture.countingKeys.encryptorsRequested)
    }

    @Test
    fun `should give moved requests the kept client's newest details`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val kept = RequestClientSnapshot.stub()
        fixture.request(kept)
        val keptContact = ClientContact.stub(fullName = "Kept Name", updatedAt = Instant.fromEpochSeconds(20))
        fixture.update(kept.id, keptContact)
        val merged = RequestClientSnapshot.stub().copy(fullName = "Merged Name")
        val moved = fixture.request(merged, note = "Merged note")

        whenn()
        suspendTransaction { fixture.sut.reassignClients(fixture.businessId, listOf(merged.id), kept.id) }

        then()
        fixture.subjectKeys.shred(merged.id)
        val read = fixture.read(moved.id)
        assertEquals("Kept Name", read.client.fullName)
        assertEquals(keptContact.updatedAt, read.client.detailsUpdatedAt)
        assertEquals("Merged note", read.note)
    }
}
