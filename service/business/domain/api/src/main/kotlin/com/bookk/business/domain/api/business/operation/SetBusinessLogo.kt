package com.bookk.business.domain.api.business.operation

import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface SetBusinessLogo {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, image: ByteArray): Result<BusinessLogo>

    sealed interface Error {
        class FileTooLarge :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_LOGO_FILE_TOO_LARGE,
                message = "The logo file must be at most 200 KB",
            ),
            Error

        class FormatUnsupported :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_LOGO_FORMAT_UNSUPPORTED,
                message = "The logo must be a PNG or JPEG image",
            ),
            Error

        class NotSquare :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_LOGO_NOT_SQUARE,
                message = "The logo must be square",
            ),
            Error

        class DimensionsTooLarge :
            BusinessError(
                statusCode = HttpStatusCode.UnprocessableEntity.value,
                code = BusinessErrorCodes.BUSINESS_LOGO_DIMENSIONS_TOO_LARGE,
                message = "The logo must be at most 256 by 256 pixels",
            ),
            Error
    }
}
