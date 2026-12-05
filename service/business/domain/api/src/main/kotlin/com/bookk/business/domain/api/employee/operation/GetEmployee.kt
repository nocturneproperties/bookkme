package com.bookk.business.domain.api.employee.operation

import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.core.domain.entity.BusinessError
import io.ktor.http.HttpStatusCode
import kotlin.uuid.Uuid

interface GetEmployee {
    suspend operator fun invoke(userId: Uuid, businessId: Uuid, id: Uuid): Result<Employee>

    sealed interface Error {
        class NotFound :
            BusinessError(
                statusCode = HttpStatusCode.NotFound.value,
                code = BusinessErrorCodes.BUSINESS_EMPLOYEE_NOT_EXISTS,
                message = "Employee not found",
            ),
            Error
    }
}
