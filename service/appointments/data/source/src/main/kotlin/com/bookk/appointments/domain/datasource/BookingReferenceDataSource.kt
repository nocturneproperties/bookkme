package com.bookk.appointments.domain.datasource

import kotlin.uuid.Uuid

interface BookingReferenceDataSource {
    suspend fun getTaken(businessId: Uuid, candidates: Collection<Int>): Set<Int>
}
