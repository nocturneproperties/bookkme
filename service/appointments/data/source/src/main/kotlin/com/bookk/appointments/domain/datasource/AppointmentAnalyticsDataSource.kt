package com.bookk.appointments.domain.datasource

import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.PriceUnit
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AppointmentAnalyticsDataSource {
    suspend fun getPriceUnit(businessId: Uuid): PriceUnit?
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
}
