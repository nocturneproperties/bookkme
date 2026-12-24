package com.bookk.auth.domain.impl.operation.authentication

import com.bookk.auth.domain.api.authentication.entity.VerifySignInRequest
import com.bookk.auth.domain.api.authentication.operation.FinishAssertion
import com.bookk.auth.domain.api.authentication.operation.SignIn
import com.bookk.auth.domain.api.token.entity.AuthTokens
import com.bookk.auth.domain.impl.operation.DeviceSignIn
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.Language

internal class SignInImpl(
    private val finishAssertion: FinishAssertion,
    private val deviceSignIn: DeviceSignIn,
    private val transactionManager: TransactionManager,
) : SignIn {
    override suspend fun invoke(
        request: VerifySignInRequest,
        language: Language,
    ): Result<AuthTokens> = transactionManager.transaction {
        val account = finishAssertion(request).getOrThrow().authInfo
        deviceSignIn.signIn(account, request.deviceInfo.deviceUUID, request.deviceInfo.deviceName, language)
    }
}
