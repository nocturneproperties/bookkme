package com.bookk.appointments.data.datasource

import org.jetbrains.exposed.v1.core.Expression
import org.jetbrains.exposed.v1.core.QueryBuilder
import kotlin.time.Duration
import kotlin.time.Instant

internal class ShiftedTimestamp(
    private val timestamp: Expression<Instant>,
    private val shift: Duration,
) : Expression<Instant>() {
    override fun toQueryBuilder(queryBuilder: QueryBuilder) {
        queryBuilder {
            +"TIMESTAMPADD(SECOND, ${shift.inWholeSeconds}, "
            +timestamp
            +")"
        }
    }
}
