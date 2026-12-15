package com.bookk.business.domain.api.employee.operation

import kotlin.uuid.Uuid

interface UpdateEmployeeDeparture {
    suspend operator fun invoke(userId: Uuid): Result<Unit>
}
