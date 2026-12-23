package com.bookk.debug.microservice.signin

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken.Source
import com.bookk.auth.domain.datasource.AccountDataSource
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.transactionOrThrow
import com.bookk.core.domain.entity.Language
import com.bookk.core.domain.entity.runSuspendCatching
import com.bookk.debug.microservice.signin.SignInWithoutPasskey.Error.EmailDomainUnsupported
import com.bookk.debug.microservice.signin.SignInWithoutPasskey.Error.InvalidEmailFormat
import com.bookk.debug.microservice.signin.SignInWithoutPasskeyRequest.DeviceInfo
import com.bookk.server.auth.client.AuthEvent
import com.bookk.server.user.client.UserClient
import com.bookk.server.user.client.api.CreateUserRequest
import com.bookk.user.domain.api.entity.AcceptedLegalDocuments
import com.bookk.user.domain.api.operation.GetUserByEmail
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import library.email.PlaceholderEmail
import library.validation.EmailValidator
import kotlin.uuid.Uuid

internal class SignInWithoutPasskeyImpl(
    private val accountDataSource: AccountDataSource,
    private val deviceDataSource: DeviceDataSource,
    private val userClient: UserClient,
    private val generateAuthToken: GenerateAuthToken,
    private val eventProducer: StandardEventProducer,
    private val transactionManager: TransactionManager,
) : SignInWithoutPasskey {

    private val oneAtATime = Mutex()

    override suspend fun invoke(request: SignInWithoutPasskeyRequest, language: Language): Result<AuthTokens> {
        if (!EmailValidator.isValid(request.email)) return Result.failure(InvalidEmailFormat())

        return runSuspendCatching {
            oneAtATime.withLock {
                val userId = findUser(request.email) ?: createUser(request)
                signIn(userId, request.deviceInfo, language)
            }
        }
    }

    private suspend fun findUser(email: String): Uuid? {
        return userClient
            .getUserByEmail(email)
            .map { it.id }
            .getOrElse { failure -> if (failure is GetUserByEmail.Error.UserNotFound) null else throw failure }
    }

    private suspend fun createUser(request: SignInWithoutPasskeyRequest): Uuid {
        if (PlaceholderEmail.isPlaceholder(request.email)) throw EmailDomainUnsupported()

        val newUser = CreateUserRequest(
            name = request.name ?: request.email.substringBefore('@'),
            lastName = request.lastName.orEmpty(),
            email = request.email,
            acceptedDocuments = request.acceptedDocuments ?: AcceptedLegalDocuments(null, null, null),
            telegramUserId = null,
            telegramUsername = null,
        )
        return userClient.createUser(newUser).getOrThrow()
    }

    private suspend fun signIn(
        userId: Uuid,
        deviceInfo: DeviceInfo,
        language: Language,
    ): AuthTokens = transactionManager.transactionOrThrow {
        val authId = accountDataSource.lockAccountOfUser(userId)?.id ?: createAccount(userId)

        createOrRefreshDevice(authId, userId, deviceInfo, language)
        generateAuthToken(Source.InitialAuthentication(authId, deviceInfo.deviceUUID)).getOrThrow()
    }

    private suspend fun createAccount(userId: Uuid): Uuid {
        val account = Authentication(id = Uuid.random(), userId = userId, uuid = Uuid.random())
        return accountDataSource.createAuthorization(account).id
    }

    private suspend fun createOrRefreshDevice(
        authId: Uuid,
        userId: Uuid,
        deviceInfo: DeviceInfo,
        language: Language,
    ) {
        val deviceUuid = deviceInfo.deviceUUID
        val newDeviceId = deviceDataSource.insertDevice(authId, deviceUuid, deviceInfo.deviceName, language)
        if (newDeviceId != null) {
            eventProducer.send(AuthEvent.DeviceCreated(authId, userId, deviceUuid, language))
        } else {
            deviceDataSource.updateLanguage(authId, deviceUuid, language)
            eventProducer.send(AuthEvent.DeviceLanguageUpdated(deviceUuid, language, authId = authId))
        }
    }
}
