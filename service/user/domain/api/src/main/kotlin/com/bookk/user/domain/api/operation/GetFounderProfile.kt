package com.bookk.user.domain.api.operation

import com.bookk.core.domain.entity.BusinessError
import com.bookk.user.domain.api.entity.FounderProfile
import com.bookk.user.domain.api.error.UserErrorCodes
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetFounderProfile {

    suspend operator fun invoke(userId: Uuid): Result<FounderProfile>

    sealed interface Error {
        class UserNotFound :
            BusinessError(
                statusCode = HttpStatusCode.NotFound.value,
                code = UserErrorCodes.USER_NOT_EXIST,
                message = "User not found",
            ),
            Error
    }
}
