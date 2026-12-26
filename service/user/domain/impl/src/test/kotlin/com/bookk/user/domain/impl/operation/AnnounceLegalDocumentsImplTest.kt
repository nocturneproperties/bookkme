package com.bookk.user.domain.impl.operation

import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentChanges
import com.bookk.user.domain.api.entity.LegalDocumentNotice
import com.bookk.user.domain.api.entity.LegalDocumentVersion
import com.bookk.user.domain.datasource.LegalDocumentDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnnounceLegalDocumentsImplTest {

    private class SutFixture {
        val legalDocumentDataSource = mockk<LegalDocumentDataSource>()
        val eventProducer = mockk<StandardEventProducer>()
        val transactionManager = mockk<TransactionManager> { mockTransaction() }
        val sent = mutableListOf<UserEvent.LegalDocumentAnnounced>()
        val changedInTransaction = mutableListOf<Boolean>()
        val sut = AnnounceLegalDocumentsImpl(legalDocumentDataSource, eventProducer, transactionManager)

        init {
            coEvery { legalDocumentDataSource.clearNotice(any()) } coAnswers {
                changedInTransaction += transactionManager.isInTransaction()
                true
            }
            coEvery { eventProducer.send(any<UserEvent.LegalDocumentAnnounced>(), any()) } coAnswers {
                sent += firstArg<UserEvent.LegalDocumentAnnounced>()
                changedInTransaction += transactionManager.isInTransaction()
            }
        }
    }

    @Test
    fun `should queue each notice and clear its mark in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val policy = LegalDocumentVersion.stub(
            version = "2027-03-01",
            url = "https://bookkme.com/privacy/2027-03-01",
            effectiveAt = Instant.parse("2027-03-01T00:00:00Z"),
        )
        val terms = LegalDocumentVersion.stub(document = LegalDocument.TERMS_OF_SERVICE)
        val userId = Uuid.random()
        val changes = LegalDocumentChanges(en = "New provider", uk = "Новий постачальник", pl = "Nowy dostawca")
        val notices = listOf(LegalDocumentNotice(userId, policy, changes), LegalDocumentNotice.stub(userId, terms))
        coEvery { fixture.legalDocumentDataSource.getNotices(12) } returns notices

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertTrue(result.isSuccess)
        assertEquals(listOf(policy.document, terms.document), fixture.sent.map { it.document })
        with(fixture.sent.first()) {
            assertEquals(userId, this.userId)
            assertEquals(changes, this.changes)
            assertEquals(policy, LegalDocumentVersion(document, version, url, effectiveAt))
        }
        assertEquals(List(4) { true }, fixture.changedInTransaction)
        notices.forEach { coVerify(exactly = 1) { fixture.legalDocumentDataSource.clearNotice(it) } }
        coVerify(exactly = 3) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should send nothing when another server already cleared the mark`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val notice = LegalDocumentNotice.stub()
        coEvery { fixture.legalDocumentDataSource.getNotices(any()) } returns listOf(notice)
        coEvery { fixture.legalDocumentDataSource.clearNotice(notice) } returns false

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun `should queue the other notices when one fails and report the failure`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failing = LegalDocumentNotice.stub()
        val other = LegalDocumentNotice.stub()
        val error = RuntimeException("database unreachable")
        coEvery { fixture.legalDocumentDataSource.getNotices(any()) } returns listOf(failing, other)
        coEvery { fixture.legalDocumentDataSource.clearNotice(failing) } throws error

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertSame(error, result.exceptionOrNull())
        assertEquals(listOf(other.userId), fixture.sent.map { it.userId })
    }

    @Test
    fun `should do nothing when nobody is marked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.legalDocumentDataSource.getNotices(any()) } returns emptyList()

        whenn()
        val result = fixture.sut.invoke()

        then()
        assertTrue(result.isSuccess)
        assertTrue(fixture.sent.isEmpty())
    }
}
