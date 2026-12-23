package com.bookk.debug.microservice.signin

import com.bookk.auth.domain.api.authentication.entity.LockedAccount
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.CreateUserRequest
import com.bookk.server.user.client.api.UserSnapshot
import com.bookk.user.domain.api.entity.AcceptedLegalDocuments
import com.bookk.user.domain.api.operation.CreateUser
import com.bookk.user.domain.api.operation.GetUserByEmail
import io.mockk.MockKMatcherScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class SignInWithoutPasskeyImplTest {

    private class SutFixture(val request: SignInWithoutPasskeyRequest = SignInWithoutPasskeyRequest.stub()) {
        val accountDataSource = mockk<AccountDataSource>()
        val deviceDataSource = mockk<DeviceDataSource>()
        val userClient = mockk<UserClient>()
        val generateAuthToken = mockk<GenerateAuthToken>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val transactionManager = mockk<TransactionManager>()
        val sut = SignInWithoutPasskeyImpl(
            accountDataSource,
            deviceDataSource,
            userClient,
            generateAuthToken,
            eventProducer,
            transactionManager,
        )
        val tokens = AuthTokens.stub()
        val userId = Uuid.random()
        val account = LockedAccount.stub()
        val deviceUuid = request.deviceInfo.deviceUUID

        fun existingUser() {
            transactionManager.mockTransaction()
            coEvery { userClient.getUserByEmail(request.email) } returns Result.success(UserSnapshot.stub(id = userId))
            coEvery { accountDataSource.lockAccountOfUser(userId) } returns account
            coEvery { deviceDataSource.insertDevice(any(), deviceUuid, any(), any()) } returns Uuid.random()
            coEvery { generateAuthToken(any()) } returns Result.success(tokens)
        }

        fun unknownUser() {
            existingUser()
            coEvery { userClient.getUserByEmail(request.email) } returns
                Result.failure(GetUserByEmail.Error.UserNotFound())
            coEvery { userClient.createUser(any()) } returns Result.success(userId)
            missingAccount()
        }

        fun missingAccount() {
            coEvery { accountDataSource.lockAccountOfUser(userId) } returns null
            coEvery { accountDataSource.createAuthorization(any()) } answers { firstArg() }
        }

        fun MockKMatcherScope.initialAuthentication(authId: Uuid): GenerateAuthToken.Source {
            return match<GenerateAuthToken.Source.InitialAuthentication> {
                it.authId == authId && it.deviceUUID == deviceUuid
            }
        }
    }

    @Test
    fun `should sign an existing account in on a new device`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.existingUser()

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.UK)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
        coVerify(exactly = 1) { fixture.generateAuthToken(with(fixture) { initialAuthentication(account.id) }) }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AuthEvent.DeviceCreated::class), any()) }
        coVerify(exactly = 0) { fixture.userClient.createUser(any()) }
        coVerify(exactly = 0) { fixture.accountDataSource.createAuthorization(any()) }
    }

    @Test
    fun `should update the language of a device the account already has`() = runUnitTest {
        given()
        val fixture = SutFixture()
        with(fixture) {
            existingUser()
            coEvery { deviceDataSource.insertDevice(account.id, deviceUuid, any(), Language.PL) } returns null
            coEvery { deviceDataSource.updateLanguage(account.id, deviceUuid, Language.PL) } just runs
        }

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.PL)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
        coVerify(exactly = 1) { fixture.deviceDataSource.updateLanguage(fixture.account.id, any(), Language.PL) }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AuthEvent.DeviceLanguageUpdated::class), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any(AuthEvent.DeviceCreated::class), any()) }
    }

    @Test
    fun `should create the missing account of an existing user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.existingUser()
        fixture.missingAccount()

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
        coVerify(exactly = 1) { fixture.accountDataSource.createAuthorization(match { it.userId == fixture.userId }) }
        coVerify(exactly = 0) { fixture.userClient.createUser(any()) }
    }

    @Test
    fun `should create a user and an account for an unknown email`() = runUnitTest {
        given()
        val documents = AcceptedLegalDocuments("2026-01-01", "2025-06-01", null)
        val request = SignInWithoutPasskeyRequest.stub(name = "Ann", lastName = "Lee", acceptedDocuments = documents)
        val fixture = SutFixture(request)
        val created = slot<CreateUserRequest>()
        with(fixture) {
            unknownUser()
            coEvery { userClient.createUser(capture(created)) } returns Result.success(userId)
        }

        whenn()
        val result = fixture.sut.invoke(request, Language.EN)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
        assertEquals(request.email, created.captured.email)
        assertEquals("Ann", created.captured.name)
        assertEquals("Lee", created.captured.lastName)
        assertEquals(documents, created.captured.acceptedDocuments)
        coVerify(exactly = 1) {
            fixture.accountDataSource.createAuthorization(match { it.userId == fixture.userId && !it.isDemo })
        }
        coVerify(exactly = 1) { fixture.eventProducer.send(any(AuthEvent.DeviceCreated::class), any()) }
    }

    @Test
    fun `should name a new user after the email when no name is sent`() = runUnitTest {
        given()
        val request = SignInWithoutPasskeyRequest.stub(email = "ann@example.com", name = null, lastName = null)
        val fixture = SutFixture(request)
        val created = slot<CreateUserRequest>()
        with(fixture) {
            unknownUser()
            coEvery { userClient.createUser(capture(created)) } returns Result.success(userId)
        }

        whenn()
        val result = fixture.sut.invoke(request, Language.EN)

        then()
        assertTrue(result.isSuccess) { result.toString() }
        assertEquals("ann", created.captured.name)
        assertEquals("", created.captured.lastName)
    }

    @Test
    fun `should leave the legal document check to the user service`() = runUnitTest {
        given()
        val request = SignInWithoutPasskeyRequest.stub(acceptedDocuments = null)
        val fixture = SutFixture(request)
        val created = slot<CreateUserRequest>()
        with(fixture) {
            unknownUser()
            coEvery { userClient.createUser(capture(created)) } returns
                Result.failure(CreateUser.Error.LegalDocumentsNotAccepted())
        }

        whenn()
        val result = fixture.sut.invoke(request, Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is CreateUser.Error.LegalDocumentsNotAccepted)
        assertEquals(AcceptedLegalDocuments(null, null, null), created.captured.acceptedDocuments)
        coVerify(exactly = 0) { fixture.accountDataSource.createAuthorization(any()) }
    }

    @Test
    fun `should create one user when two devices sign in with a new email at once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        var created = false
        with(fixture) {
            unknownUser()
            coEvery { userClient.getUserByEmail(request.email) } coAnswers {
                val known = created
                yield()
                if (known) {
                    Result.success(UserSnapshot.stub(id = userId))
                } else {
                    Result.failure(GetUserByEmail.Error.UserNotFound())
                }
            }
            coEvery { userClient.createUser(any()) } coAnswers {
                created = true
                Result.success(userId)
            }
        }

        whenn()
        val results = coroutineScope {
            List(2) { async { fixture.sut.invoke(fixture.request, Language.EN) } }.awaitAll()
        }

        then()
        assertTrue(results.all { it.isSuccess }) { results.toString() }
        coVerify(exactly = 1) { fixture.userClient.createUser(any()) }
    }

    @Test
    fun `should not create a user on a placeholder address`() = runUnitTest {
        given()
        val fixture = SutFixture(SignInWithoutPasskeyRequest.stub(email = "12345@telegramundeliverable.org"))
        fixture.unknownUser()

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is SignInWithoutPasskey.Error.EmailDomainUnsupported)
        coVerify(exactly = 0) { fixture.userClient.createUser(any()) }
    }

    @Test
    fun `should sign an existing account with a placeholder address in`() = runUnitTest {
        given()
        val fixture = SutFixture(SignInWithoutPasskeyRequest.stub(email = "12345@telegramundeliverable.org"))
        fixture.existingUser()

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertEquals(fixture.tokens, result.getOrThrow())
    }

    @Test
    fun `should not create a user when the lookup fails`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val failure = IllegalStateException("user service down")
        coEvery { fixture.userClient.getUserByEmail(any()) } returns Result.failure(failure)

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertSame(failure, result.exceptionOrNull())
        coVerify(exactly = 0) { fixture.userClient.createUser(any()) }
    }

    @Test
    fun `should refuse an invalid email before any call`() = runUnitTest {
        given()
        val fixture = SutFixture(SignInWithoutPasskeyRequest.stub(email = "not-an-email"))

        whenn()
        val result = fixture.sut.invoke(fixture.request, Language.EN)

        then()
        assertTrue(result.exceptionOrNull() is SignInWithoutPasskey.Error.InvalidEmailFormat)
        coVerify(exactly = 0) { fixture.userClient.getUserByEmail(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }
}
