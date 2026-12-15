package com.bookk.business.domain.api.employee.operation

import kotlin.time.Instant
import kotlin.uuid.Uuid

interface UpdateEmployeeDeparture {
    suspend operator fun invoke(userId: Uuid, leavesAt: Instant?): Result<Unit>
}
