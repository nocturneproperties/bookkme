package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BookingReference
import com.bookk.appointments.domain.datasource.BookingReferenceDataSource
import kotlin.random.Random
import kotlin.uuid.Uuid

internal class BookingReferences(
    private val referenceDataSource: BookingReferenceDataSource,
    private val random: Random = Random.Default,
) {

    suspend fun draw(businessId: Uuid): Int {
        repeat(MAX_ROUNDS) {
            val candidates = drawCandidates()
            val taken = referenceDataSource.getTaken(businessId, candidates)
            candidates.firstOrNull { it !in taken }?.let { return it }
        }
        error("No free booking reference found for business $businessId")
    }

    private fun drawCandidates(): List<Int> {
        return List(CANDIDATES_PER_ROUND) {
            random.nextInt(BookingReference.MIN, BookingReference.MAX + 1)
        }.distinct()
    }

    companion object {
        const val MAX_ROUNDS = 10
        private const val CANDIDATES_PER_ROUND = 8
    }
}
