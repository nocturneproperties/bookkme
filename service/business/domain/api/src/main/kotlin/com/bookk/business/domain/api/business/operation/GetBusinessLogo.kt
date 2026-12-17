package com.bookk.business.domain.api.business.operation

import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetBusinessLogo {
    suspend operator fun invoke(businessId: Uuid): Result<LogoImage>

    sealed interface Error {
        class NotFound :
            BusinessError(
                statusCode = HttpStatusCode.NotFound.value,
                code = BusinessErrorCodes.BUSINESS_LOGO_NOT_FOUND,
                message = "The business has no logo",
            ),
            Error
    }
}
