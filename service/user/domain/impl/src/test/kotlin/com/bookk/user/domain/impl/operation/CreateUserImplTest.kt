package com.bookk.user.domain.impl.operation

import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.AcceptedLegalDocuments
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentAcceptance
import com.bookk.user.domain.api.entity.LegalDocumentError
import com.bookk.user.domain.api.entity.LegalDocumentVersion
import com.bookk.user.domain.api.entity.NewUser
import com.bookk.user.domain.api.entity.User
import com.bookk.user.domain.api.operation.CreateUser
import com.bookk.user.domain.datasource.LegalDocumentDataSource
import com.bookk.user.domain.datasource.UserDataSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class CreateUserImplTest {

    private class SutFixture {
        val userDataSource = mockk<UserDataSource>()
        val legalDocumentDataSource = mockk<LegalDocumentDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val sut = CreateUserImpl(userDataSource, legalDocumentDataSource, transactionManager, eventProducer)
    }

    private val policy = LegalDocumentVersion.stub(version = "2026-01-01")
    private val terms = LegalDocumentVersion.stub(document = LegalDocument.TERMS_OF_SERVICE, version = "2025-06-01")

    @Test
    fun `should insert user and return its id when nothing is published`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub(name = "Ann", lastName = "Lee", email = "ann@example.com")
        val inserted = slot<User>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns emptyList()
            coEvery { userDataSource.insertNewUser(capture(inserted)) } returns created
        }

        whenn()
        val result = fixture.sut.invoke(
            NewUser("Ann", "Lee", "ann@example.com", AcceptedLegalDocuments(null, null, null), null, null),
        )

        then()
        assertEquals(created.id, result.getOrNull()?.id)
        assertEquals(listOf("Ann", "Lee", "ann@example.com"), with(inserted.captured) { listOf(name, lastName, email) })
        assertEquals(null, inserted.captured.phone)
        assertEquals(null, inserted.captured.telegramUserId)
        coVerify(exactly = 0) { fixture.legalDocumentDataSource.recordAcceptance(any(), any()) }
    }

    @Test
    fun `should store and publish the Telegram id and username of a user signing up with Telegram`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub(telegramUserId = 123456789, telegramUsername = "ann_lee")
        val inserted = slot<User>()
        val published = slot<UserEvent.Updated>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns emptyList()
            coEvery { userDataSource.insertNewUser(capture(inserted)) } returns created
            coEvery { eventProducer.send(capture(published), any()) } just runs
        }

        whenn()
        val newUser = newUser(AcceptedLegalDocuments(null, null, null))
        val result = fixture.sut.invoke(newUser.copy(telegramUserId = 123456789, telegramUsername = "ann_lee"))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        assertEquals(123456789L, inserted.captured.telegramUserId)
        assertEquals(123456789L, published.captured.telegramUserId)
        assertEquals("ann_lee", inserted.captured.telegramUsername)
        assertEquals("ann_lee", published.captured.telegramUsername)
    }

    @Test
    fun `should record the accepted versions in effect for the new user after creating it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub()
        val recorded = mutableListOf<LegalDocumentAcceptance>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy, terms)
            coEvery { legalDocumentDataSource.getVersion(policy.document, policy.version) } returns policy
            coEvery { legalDocumentDataSource.getVersion(terms.document, terms.version) } returns terms
            coEvery { userDataSource.insertNewUser(any()) } returns created
            coEvery { legalDocumentDataSource.recordAcceptance(created.id, capture(recorded)) } just runs
        }

        whenn()
        val result = fixture.sut.invoke(newUser(AcceptedLegalDocuments(policy.version, terms.version, null)))

        then()
        assertTrue(result.isSuccess)
        assertEquals(
            setOf(policy.document to policy.version, terms.document to terms.version),
            recorded.map { it.document to it.version }.toSet(),
        )
        coVerifyOrder {
            fixture.userDataSource.insertNewUser(any())
            fixture.legalDocumentDataSource.recordAcceptance(created.id, any())
        }
    }

    @Test
    fun `should publish the created profile so other services learn the verified email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub(name = "Ann", lastName = "Lee", email = "ann@example.com", phone = null)
        val published = slot<UserEvent.Updated>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns emptyList()
            coEvery { userDataSource.insertNewUser(any()) } returns created
            coEvery { eventProducer.send(capture(published), any()) } just runs
        }

        whenn()
        val result = fixture.sut.invoke(
            NewUser("Ann", "Lee", "ann@example.com", AcceptedLegalDocuments(null, null, null), null, null),
        )

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.eventProducer.send(any(UserEvent.Updated::class), any()) }
        assertEquals(
            listOf(created.id.toString(), "Ann", "Lee", "ann@example.com", null),
            with(published.captured) { listOf(userId.toString(), name, lastName, email, phone) },
        )
    }

    @Test
    fun `should publish nothing when the legal documents are not accepted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy)
        }

        whenn()
        val result = fixture.sut.invoke(newUser(AcceptedLegalDocuments(null, null, null)))

        then()
        assertTrue(result.exceptionOrNull() is CreateUser.Error.LegalDocumentsNotAccepted)
        coVerify(exactly = 0) { fixture.eventProducer.send(any(UserEvent.Updated::class), any()) }
    }

    @Test
    fun `should fail with LegalDocumentsNotAccepted and create nothing for an unaccepted document`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy, terms)
            coEvery { legalDocumentDataSource.getVersion(policy.document, policy.version) } returns policy
        }

        whenn()
        val result = fixture.sut.invoke(
            newUser(
                AcceptedLegalDocuments(
                    privacyPolicy = policy.version,
                    termsOfService = null,
                    dataProcessingAgreement = null,
                ),
            ),
        )

        then()
        assertTrue(result.exceptionOrNull() is CreateUser.Error.LegalDocumentsNotAccepted)
        coVerify(exactly = 0) { fixture.userDataSource.insertNewUser(any()) }
        coVerify(exactly = 0) { fixture.legalDocumentDataSource.recordAcceptance(any(), any()) }
    }

    @Test
    fun `should fail with LegalDocumentsNotAccepted when only an outdated version is accepted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val earlierPolicy = LegalDocumentVersion.stub(version = "2025-01-01")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy)
            coEvery { legalDocumentDataSource.getVersion(earlierPolicy.document, earlierPolicy.version) } returns
                earlierPolicy
        }

        whenn()
        val result = fixture.sut.invoke(
            newUser(
                AcceptedLegalDocuments(
                    privacyPolicy = earlierPolicy.version,
                    termsOfService = null,
                    dataProcessingAgreement = null,
                ),
            ),
        )

        then()
        assertTrue(result.exceptionOrNull() is CreateUser.Error.LegalDocumentsNotAccepted)
        coVerify(exactly = 0) { fixture.userDataSource.insertNewUser(any()) }
    }

    @Test
    fun `should fail with VersionUnknown and create nothing for a version that was never published`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy)
            coEvery { legalDocumentDataSource.getVersion(LegalDocument.PRIVACY_POLICY, "unpublished") } returns null
        }

        whenn()
        val result = fixture.sut.invoke(
            newUser(
                AcceptedLegalDocuments(
                    privacyPolicy = "unpublished",
                    termsOfService = null,
                    dataProcessingAgreement = null,
                ),
            ),
        )

        then()
        assertTrue(result.exceptionOrNull() is LegalDocumentError.VersionUnknown)
        coVerify(exactly = 0) { fixture.userDataSource.insertNewUser(any()) }
        coVerify(exactly = 0) { fixture.legalDocumentDataSource.recordAcceptance(any(), any()) }
    }

    @Test
    fun `should return failure when datasource throws`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns emptyList()
            coEvery { userDataSource.insertNewUser(any()) } throws RuntimeException("constraint violation")
        }

        whenn()
        val result = fixture.sut.invoke(newUser(AcceptedLegalDocuments(null, null, null)))

        then()
        assertTrue(result.isFailure)
    }

    private fun newUser(acceptedDocuments: AcceptedLegalDocuments) = NewUser(
        name = "Alice",
        lastName = "Smith",
        email = "user@example.com",
        acceptedDocuments = acceptedDocuments,
        telegramUserId = null,
        telegramUsername = null,
    )

    @Test
    fun `should create the user without the data processing agreement when they start no business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub()
        val agreement = LegalDocumentVersion.stub(document = LegalDocument.DATA_PROCESSING_AGREEMENT)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy, agreement)
            coEvery { legalDocumentDataSource.getVersion(policy.document, policy.version) } returns policy
            coEvery { userDataSource.insertNewUser(any()) } returns created
            coEvery { legalDocumentDataSource.recordAcceptance(created.id, any()) } just runs
        }

        whenn()
        val result = fixture.sut.invoke(newUser(AcceptedLegalDocuments(policy.version, null, null)))

        then()
        assertEquals(created.id, result.getOrNull()?.id)
        coVerify(exactly = 1) { fixture.legalDocumentDataSource.recordAcceptance(created.id, any()) }
    }

    @Test
    fun `should refuse a user starting a business who did not accept the data processing agreement`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val agreement = LegalDocumentVersion.stub(document = LegalDocument.DATA_PROCESSING_AGREEMENT)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy, agreement)
            coEvery { legalDocumentDataSource.getVersion(policy.document, policy.version) } returns policy
        }

        whenn()
        val newUser = newUser(AcceptedLegalDocuments(policy.version, null, null)).copy(startsBusiness = true)
        val result = fixture.sut.invoke(newUser)

        then()
        assertTrue(result.exceptionOrNull() is CreateUser.Error.LegalDocumentsNotAccepted)
        coVerify(exactly = 0) { fixture.userDataSource.insertNewUser(any()) }
    }

    @Test
    fun `should record the data processing agreement accepted by a user starting a business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = User.stub()
        val agreement = LegalDocumentVersion.stub(document = LegalDocument.DATA_PROCESSING_AGREEMENT)
        val recorded = mutableListOf<LegalDocumentAcceptance>()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns listOf(policy, agreement)
            coEvery { legalDocumentDataSource.getVersion(policy.document, policy.version) } returns policy
            coEvery { legalDocumentDataSource.getVersion(agreement.document, agreement.version) } returns agreement
            coEvery { userDataSource.insertNewUser(any()) } returns created
            coEvery { legalDocumentDataSource.recordAcceptance(created.id, capture(recorded)) } just runs
        }

        whenn()
        val accepted = AcceptedLegalDocuments(policy.version, null, agreement.version)
        val result = fixture.sut.invoke(newUser(accepted).copy(startsBusiness = true))

        then()
        assertEquals(created.id, result.getOrNull()?.id)
        assertEquals(setOf(policy.document, agreement.document), recorded.map { it.document }.toSet())
    }
}
