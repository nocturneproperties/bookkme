package library.outbox.datasource

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import com.bookk.core.data.eventstreaming.DltEvent
import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.data.eventstreaming.Parked
import com.bookk.core.data.eventstreaming.ParkedPayload
import com.bookk.core.data.eventstreaming.impl.PersonalTestEvent
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.core.trace.Trace
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.withContext
import library.outbox.personal.MarkingPersonalDataCipher
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class SealingExhaustedEventDataSourceTest {

    private class SutFixture {
        val rows = mockk<ExhaustedEventRowDataSource>()
        val cipher = MarkingPersonalDataCipher()
        val sut = SealingExhaustedEventDataSource(rows, cipher, TestClock(NOW))
        val saved = slot<DltEvent>()
        val savedEncrypted = slot<Boolean>()
        val savedNextAttemptAt = slot<Instant?>()
        val savedTrace = slot<Trace?>()

        fun acceptSaves() {
            coEvery {
                rows.save(
                    dltEvent = capture(saved),
                    personalDataEncrypted = capture(savedEncrypted),
                    nextAttemptAt = captureNullable(savedNextAttemptAt),
                    trace = captureNullable(savedTrace),
                )
            } just Runs
        }

        fun lockReturns(vararg locked: ExhaustedEventRow) {
            coEvery { rows.takeDue(NOW, UNTIL, LIMIT) } returns locked.toList()
        }
    }

    private fun personalEvent(userId: Uuid = Uuid.random()): PersonalTestEvent {
        return PersonalTestEvent(userId = userId, name = "Alice", topic = TOPIC)
    }

    private fun row(payload: ByteArray, personalDataEncrypted: Boolean): ExhaustedEventRow {
        return ExhaustedEventRow(
            id = Uuid.random(),
            event = DltEvent.stub(originalTopic = TOPIC, payload = payload),
            personalDataEncrypted = personalDataEncrypted,
            trace = TRACE,
        )
    }

    @Test
    fun `should park an event with the trace it failed in and return it with that trace`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()
        fixture.lockReturns(row(byteArrayOf(1), personalDataEncrypted = false))

        whenn()
        withContext(TRACE) { fixture.sut.save(personalEvent(), DltEvent.stub(originalTopic = TOPIC)) }
        val due = fixture.sut.takeDue(NOW, UNTIL, LIMIT)

        then()
        assertEquals(TRACE, fixture.savedTrace.captured)
        assertEquals(listOf(TRACE), due.map { it.trace })
    }

    @Test
    fun `should schedule the next attempt of a failing event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()

        whenn()
        fixture.sut.save(personalEvent(), DltEvent.stub(originalTopic = TOPIC, delayedAttempts = 1))

        then()
        assertEquals(NOW + 4.minutes, fixture.savedNextAttemptAt.captured)
        assertEquals(1, fixture.saved.captured.delayedAttempts)
    }

    @Test
    fun `should not schedule another attempt of an event that cannot be decoded`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()

        whenn()
        fixture.sut.saveUndecodable(DltEvent.stub(originalTopic = TOPIC))

        then()
        assertNull(fixture.savedNextAttemptAt.captured)
    }

    @Test
    fun `should store a personal event with its whole payload sealed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()
        val event = personalEvent()
        val plaintext = byteArrayOf(1, 2, 3)

        whenn()
        val parked = fixture.sut.save(event, DltEvent.stub(originalTopic = TOPIC, payload = plaintext))

        then()
        assertEquals(Parked.Stored, parked)
        assertTrue(fixture.savedEncrypted.captured)
        assertArrayEquals(plaintext, MarkingPersonalDataCipher.plaintextOf(fixture.saved.captured.payload))
    }

    @Test
    fun `should store an event without personal data as plaintext`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()
        val dltEvent = DltEvent.stub(originalTopic = TOPIC, payload = byteArrayOf(1, 2, 3))

        whenn()
        val parked = fixture.sut.save(mockk<EventStreaming.Event<String>>(), dltEvent)

        then()
        assertEquals(Parked.Stored, parked)
        assertFalse(fixture.savedEncrypted.captured)
        assertEquals(dltEvent, fixture.saved.captured)
    }

    @Test
    fun `should not store a personal event whose data subject was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        fixture.cipher.erase(DataSubject.User(userId))

        whenn()
        val parked = fixture.sut.save(personalEvent(userId), DltEvent.stub(originalTopic = TOPIC))

        then()
        assertEquals(Parked.SubjectErased, parked)
        coVerify(exactly = 0) { fixture.rows.save(any(), any(), any(), any()) }
    }

    @Test
    fun `should seal an undecodable event that names its data subject`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()
        val subject = DataSubjectIds.of(DataSubject.User(Uuid.random()))
        val plaintext = byteArrayOf(1, 2, 3)
        val dltEvent = DltEvent.stub(originalTopic = TOPIC, payload = plaintext, dataSubject = subject)

        whenn()
        val parked = fixture.sut.saveUndecodable(dltEvent)

        then()
        assertEquals(Parked.Stored, parked)
        assertTrue(fixture.savedEncrypted.captured)
        assertArrayEquals(plaintext, MarkingPersonalDataCipher.plaintextOf(fixture.saved.captured.payload))
    }

    @Test
    fun `should store an undecodable event that names no data subject as plaintext`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.acceptSaves()
        val dltEvent = DltEvent.stub(originalTopic = TOPIC, payload = byteArrayOf(1, 2, 3))

        whenn()
        val parked = fixture.sut.saveUndecodable(dltEvent)

        then()
        assertEquals(Parked.Stored, parked)
        assertFalse(fixture.savedEncrypted.captured)
        assertEquals(dltEvent, fixture.saved.captured)
    }

    @Test
    fun `should not store an undecodable event whose data subject was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val subject = DataSubject.User(Uuid.random())
        fixture.cipher.erase(subject)

        whenn()
        val parked = fixture.sut.saveUndecodable(
            DltEvent.stub(originalTopic = TOPIC, dataSubject = DataSubjectIds.of(subject)),
        )

        then()
        assertEquals(Parked.SubjectErased, parked)
        coVerify(exactly = 0) { fixture.rows.save(any(), any(), any(), any()) }
    }

    @Test
    fun `should open a sealed parked payload`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val event = personalEvent()
        val plaintext = byteArrayOf(1, 2, 3)
        val sealed = row(MarkingPersonalDataCipher.sealed(event.dataSubject, plaintext), personalDataEncrypted = true)
        fixture.lockReturns(sealed)

        whenn()
        val locked = fixture.sut.takeDue(NOW, UNTIL, LIMIT).single()

        then()
        assertEquals(sealed.id, locked.id)
        assertEquals(TOPIC, locked.originalTopic)
        assertEquals(sealed.event.occurredAt, locked.parkedAt)
        assertEquals(ParkedPayload.Readable(plaintext), locked.payload)
    }

    @Test
    fun `should read a payload parked as plaintext as it was stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val plaintext = byteArrayOf(1, 2, 3)
        fixture.lockReturns(row(plaintext, personalDataEncrypted = false))

        whenn()
        val locked = fixture.sut.takeDue(NOW, UNTIL, LIMIT).single()

        then()
        assertEquals(ParkedPayload.Readable(plaintext), locked.payload)
    }

    @Test
    fun `should report a parked payload whose data subject was erased`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val sealed = MarkingPersonalDataCipher.sealed(DataSubject.User(userId), byteArrayOf(1, 2, 3))
        fixture.lockReturns(row(sealed, personalDataEncrypted = true))
        fixture.cipher.erase(DataSubject.User(userId))

        whenn()
        val locked = fixture.sut.takeDue(NOW, UNTIL, LIMIT).single()

        then()
        assertEquals(ParkedPayload.SubjectErased, locked.payload)
    }

    @Test
    fun `should report a sealed parked payload that cannot be opened`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.lockReturns(row(byteArrayOf(0x7f, 0x7f, 0x7f), personalDataEncrypted = true))

        whenn()
        val locked = fixture.sut.takeDue(NOW, UNTIL, LIMIT).single()

        then()
        assertTrue(locked.payload is ParkedPayload.Unreadable)
    }

    @Test
    fun `should request a replay of every stored row`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.rows.requestReplayOfGivenUp() } just Runs

        whenn()
        fixture.sut.requestReplayOfGivenUp()

        then()
        coVerify(exactly = 1) { fixture.rows.requestReplayOfGivenUp() }
    }

    @Test
    fun `should delete the stored rows`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = listOf(Uuid.random())
        coEvery { fixture.rows.delete(ids) } just Runs

        whenn()
        fixture.sut.delete(ids)

        then()
        coVerify(exactly = 1) { fixture.rows.delete(ids) }
    }

    @Test
    fun `should clear the replay request of the stored rows`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = listOf(Uuid.random())
        coEvery { fixture.rows.giveUp(ids) } just Runs

        whenn()
        fixture.sut.giveUp(ids)

        then()
        coVerify(exactly = 1) { fixture.rows.giveUp(ids) }
    }

    @Test
    fun `should renew and release the marks of the stored rows`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ids = listOf(Uuid.random())
        coEvery { fixture.rows.renew(ids, NOW, UNTIL) } just Runs
        coEvery { fixture.rows.release(ids) } just Runs

        whenn()
        fixture.sut.renew(ids, NOW, UNTIL)
        fixture.sut.release(ids)

        then()
        coVerify(exactly = 1) { fixture.rows.renew(ids, NOW, UNTIL) }
        coVerify(exactly = 1) { fixture.rows.release(ids) }
    }

    @Test
    fun `should count the stored rows by original topic`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.rows.countGivenUpByOriginalTopic() } returns mapOf(TOPIC to 2L)

        whenn()
        val counts = fixture.sut.countGivenUpByOriginalTopic()

        then()
        assertEquals(mapOf(TOPIC to 2L), counts)
    }

    @Test
    fun `should delete the rows parked before the cutoff`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val cutoff = Instant.fromEpochMilliseconds(0)
        coEvery { fixture.rows.deleteParkedBefore(cutoff) } returns 3

        whenn()
        val deleted = fixture.sut.deleteParkedBefore(cutoff)

        then()
        assertEquals(3, deleted)
    }

    private companion object {
        val TRACE = Trace(id = "0".repeat(32), step = "event:1", cause = "request:1")
        const val TOPIC = "sealing.topic"
        const val LIMIT = 10
        val NOW: Instant = Instant.parse("2026-12-29T12:00:00Z")
        val UNTIL: Instant = NOW + 2.minutes
    }
}
