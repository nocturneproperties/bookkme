package com.bookk.auth.domain.api.recovery.operation

import com.bookk.auth.domain.api.registration.entity.RegistrationChallengeResponse
import kotlin.uuid.Uuid

interface GetAccountRecoveryChallenge {
    suspend operator fun invoke(verificationId: Uuid, emailCode: String): Result<RegistrationChallengeResponse>
}
