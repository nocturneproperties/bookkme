package com.bookk.business.domain.api.client.operation

import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetClientsByIds {
    suspend operator fun invoke(requestUserId: Uuid, businessId: Uuid, ids: List<Uuid>): Result<List<ClientRemote>>

    sealed interface Error {
        class TooManyIds :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_BULK_READ_TOO_LARGE,
                message = "At most $MAX_IDS clients can be read at once",
            ),
            Error
    }

    companion object {
        const val MAX_IDS = 100
    }
}
