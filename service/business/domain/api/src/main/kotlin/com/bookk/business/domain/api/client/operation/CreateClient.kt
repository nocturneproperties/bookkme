package com.bookk.business.domain.api.client.operation

import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface CreateClient {
    suspend operator fun invoke(requestUserId: Uuid, businessId: Uuid, client: Client.Detached): Result<ClientRemote>

    sealed interface Error {
        class ClientExist : BusinessError(
            statusCode = HttpStatusCode.UnprocessableEntity.value,
            code = BusinessErrorCodes.BUSINESS_CLIENT_EXISTS,
            message = "Client with this email already exists",
        )

        class ClientValidationError : BusinessError(
            statusCode = HttpStatusCode.UnprocessableEntity.value,
            code = BusinessErrorCodes.BUSINESS_CLIENT_NAME_VALIDATION_ERROR,
            message = "Client name, last name, phone or email is invalid",
        )

        class MissingContactInfo : BusinessError(
            statusCode = HttpStatusCode.UnprocessableEntity.value,
            code = BusinessErrorCodes.BUSINESS_CLIENT_MISSING_CONTACT_INFO,
            message = "Client must have a phone, an email or a Telegram username",
        )

        class TelegramUsernameInvalid :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID,
                message = TELEGRAM_USERNAME_INVALID_MESSAGE,
            ),
            Error

        class ClientsLimitReached :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_CLIENTS_LIMIT_REACHED,
                message = "Business already has the maximum number of clients",
            ),
            Error
    }

    companion object {
        const val TELEGRAM_USERNAME_INVALID_MESSAGE =
            "Telegram username must be 4 to 32 Latin letters, digits or underscores, with or without a leading @"
    }
}
