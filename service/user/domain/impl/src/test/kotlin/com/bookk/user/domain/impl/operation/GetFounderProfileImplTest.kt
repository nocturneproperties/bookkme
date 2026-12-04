package com.bookk.user.domain.impl.operation

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentAcceptance
import com.bookk.user.domain.api.entity.LegalDocumentVersion
import com.bookk.user.domain.api.entity.User
import com.bookk.user.domain.api.operation.GetFounderProfile
import com.bookk.user.domain.datasource.LegalDocumentDataSource
import com.bookk.user.domain.datasource.UserDataSource
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetFounderProfileImplTest {

    private class SutFixture {
        val userDataSource = mockk<UserDataSource>()
        val legalDocumentDataSource = mockk<LegalDocumentDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = GetFounderProfileImpl(userDataSource, legalDocumentDataSource, transactionManager)

        init {
            transactionManager.mockTransaction()
        }

        fun publishes(vararg versions: LegalDocumentVersion) {
            coEvery { legalDocumentDataSource.getVersionsInEffect(any()) } returns versions.toList()
        }

        fun accepted(userId: Uuid, vararg versions: LegalDocumentVersion) {
            coEvery { legalDocumentDataSource.getAcceptances(userId) } returns versions.map {
                LegalDocumentAcceptance.stub(it.document, it.version)
            }
        }
    }

    private val policy = LegalDocumentVersion.stub(version = "2026-01-01")
    private val terms = LegalDocumentVersion.stub(document = LegalDocument.TERMS_OF_SERVICE, version = "2025-06-01")
    private val agreement = LegalDocumentVersion.stub(LegalDocument.DATA_PROCESSING_AGREEMENT, version = "2027-01-01")

    @Test
    fun `should return the profile with every document in effect accepted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val user = User.stub()
        with(fixture) {
            coEvery { userDataSource.getUserById(user.id) } returns user
            publishes(policy, terms, agreement)
            accepted(user.id, policy, terms, agreement)
        }

        whenn()
        val result = fixture.sut(user.id)

        then()
        assertEquals(FounderProfile(user, legalDocumentsAccepted = true), result.getOrNull())
    }

    @Test
    fun `should report documents not accepted when the data processing agreement is missing`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val user = User.stub()
        with(fixture) {
            coEvery { userDataSource.getUserById(user.id) } returns user
            publishes(policy, terms, agreement)
            accepted(user.id, policy, terms)
        }

        whenn()
        val result = fixture.sut(user.id)

        then()
        assertEquals(FounderProfile(user, legalDocumentsAccepted = false), result.getOrNull())
    }

    @Test
    fun `should report documents not accepted when only an earlier privacy policy was accepted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val user = User.stub()
        with(fixture) {
            coEvery { userDataSource.getUserById(user.id) } returns user
            publishes(policy, terms, agreement)
            accepted(user.id, policy.copy(version = "2025-01-01"), terms, agreement)
        }

        whenn()
        val result = fixture.sut(user.id)

        then()
        assertEquals(false, result.getOrNull()?.legalDocumentsAccepted)
    }

    @Test
    fun `should report documents accepted when nothing is published`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val user = User.stub()
        with(fixture) {
            coEvery { userDataSource.getUserById(user.id) } returns user
            publishes()
            accepted(user.id)
        }

        whenn()
        val result = fixture.sut(user.id)

        then()
        assertEquals(true, result.getOrNull()?.legalDocumentsAccepted)
    }

    @Test
    fun `should return user not found for an unknown user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        coEvery { fixture.userDataSource.getUserById(userId) } returns null

        whenn()
        val result = fixture.sut(userId)

        then()
        assertTrue(result.exceptionOrNull() is GetFounderProfile.Error.UserNotFound)
    }
}
