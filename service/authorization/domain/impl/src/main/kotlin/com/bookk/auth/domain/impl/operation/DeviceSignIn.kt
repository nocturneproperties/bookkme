package com.bookk.auth.domain.impl.operation

import com.bookk.auth.domain.api.authentication.entity.Authentication
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken
import com.bookk.auth.domain.api.token.operation.GenerateAuthToken.Source
import com.bookk.auth.domain.datasource.DeviceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.entity.Language
import com.bookk.server.auth.client.AuthEvent
import kotlin.uuid.Uuid

internal class DeviceSignIn(
    private val deviceDataSource: DeviceDataSource,
    private val generateAuthToken: GenerateAuthToken,
    private val eventProducer: StandardEventProducer,
) {

    suspend fun signIn(account: Authentication, deviceUuid: Uuid, deviceName: String, language: Language): AuthTokens {
        createOrRefreshDevice(account, deviceUuid, deviceName, language)
        return generateAuthToken(Source.InitialAuthentication(account.id, deviceUuid)).getOrThrow()
    }

    private suspend fun createOrRefreshDevice(
        account: Authentication,
        deviceUuid: Uuid,
        deviceName: String,
        language: Language,
    ) {
        val newId = deviceDataSource.insertDevice(account.id, deviceUuid, deviceName, language)
        if (newId != null) {
            eventProducer.send(AuthEvent.DeviceCreated(account.id, account.userId, deviceUuid, language))
        } else {
            deviceDataSource.updateLanguage(account.id, deviceUuid, language)
            eventProducer.send(AuthEvent.DeviceLanguageUpdated(deviceUuid, language, authId = account.id))
        }
    }
}
