package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsClientVisit
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsExpiredRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentAnalyticsDataSource {
    suspend fun getAppointments(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startsDuring: OpenEndRange<Instant>,
    ): List<AnalyticsAppointment>
    suspend fun getCompletedVisits(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startsDuring: OpenEndRange<Instant>,
    ): List<AnalyticsCompletedVisit>
    suspend fun getRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        createdDuring: OpenEndRange<Instant>,
    ): List<AnalyticsRequest>
    suspend fun getExpiredRequests(
        businessId: Uuid,
        employeeUserId: Uuid?,
        expiredDuring: OpenEndRange<Instant>,
    ): List<AnalyticsExpiredRequest>
    suspend fun getClientVisits(
        businessId: Uuid,
        employeeUserId: Uuid?,
        startingFrom: Instant?,
    ): List<AnalyticsClientVisit>
    suspend fun getScheduledClientIds(businessId: Uuid, employeeUserId: Uuid?, startingAfter: Instant): Set<Uuid>
    suspend fun getEarliestStartEndingFrom(
        businessId: Uuid,
        employeeUserId: Uuid?,
        endingFrom: Instant,
        startingBefore: Instant,
    ): Instant?
}
