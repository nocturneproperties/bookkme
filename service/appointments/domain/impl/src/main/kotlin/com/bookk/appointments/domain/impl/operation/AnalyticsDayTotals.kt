package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsBucket
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsDay
import com.bookk.appointments.domain.api.entity.AnalyticsFromNow
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequestTotals
import com.bookk.appointments.domain.api.entity.AnalyticsServiceTotal
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnalyticsDayTotals(
    private val timeZone: TimeZone,
    private val now: Instant,
    private val requestHistoryStart: LocalDate,
) {
    private val today = now.localDate()

    fun build(
        appointments: List<AnalyticsAppointment>,
        visits: List<AnalyticsCompletedVisit>,
        requests: List<AnalyticsRequest>,
    ): List<AnalyticsDay> {
        val appointmentsByDay = appointments.groupBy { DayKey(it.start.localDate(), it.employeeId) }
        val visitsByDay = visits.groupBy { DayKey(it.start.localDate(), it.employeeId) }
        val requestsByDay = requests.groupBy { DayKey(it.createdAt.localDate(), it.employeeId) }
        return (appointmentsByDay.keys + visitsByDay.keys + requestsByDay.keys)
            .sortedWith(compareBy<DayKey> { it.day }.thenBy { it.employeeId.toString() })
            .map {
                dayOf(
                    key = it,
                    appointments = appointmentsByDay[it].orEmpty(),
                    visits = visitsByDay[it].orEmpty(),
                    requests = requestsByDay[it].orEmpty(),
                )
            }
    }

    private fun dayOf(
        key: DayKey,
        appointments: List<AnalyticsAppointment>,
        visits: List<AnalyticsCompletedVisit>,
        requests: List<AnalyticsRequest>,
    ): AnalyticsDay {
        val completed = appointments.withStatus(AppointmentStatus.COMPLETED)
        return AnalyticsDay(
            day = key.day,
            employeeId = key.employeeId,
            completed = completed.size,
            cancelled = appointments.withStatus(AppointmentStatus.CANCELLED).size,
            noShow = appointments.withStatus(AppointmentStatus.NO_SHOW).size,
            unresolved = appointments.withStatus(AppointmentStatus.UNRESOLVED).size,
            scheduled = appointments.withStatus(AppointmentStatus.SCHEDULED).size,
            earned = completed.finalPriceSum(),
            lost = appointments.filter { it.status in LOST }.finalPriceSum(),
            scheduledValue = appointments.withStatus(AppointmentStatus.SCHEDULED).finalPriceSum(),
            upsellValue = completed.sumOf { it.upsell() },
            upsellVisits = completed.count { it.upsell() > 0 },
            bookedMinutes = appointments.booked().sumOf { (it.end - it.start).inWholeMinutes },
            fromNow = fromNowOn(appointments).takeIf { key.day == today },
            onlineCount = appointments.count { it.requestedAt != null },
            lastMinuteCancellations = appointments.count { it.isLastMinuteCancellation() },
            leadTimeDays = appointments.map { it.leadTimeBucket() }.toBuckets(),
            completedByHour = completed.map { it.start.toLocalDateTime(timeZone).hour }.toBuckets(),
            services = serviceTotals(visits),
            requests = requestTotals(requests).takeIf { key.day >= requestHistoryStart },
        )
    }

    private fun fromNowOn(appointments: List<AnalyticsAppointment>): AnalyticsFromNow {
        val upcoming = appointments.withStatus(AppointmentStatus.SCHEDULED).filter { it.start >= now }
        val bookedAhead = appointments.booked().sumOf {
            (it.end - maxOf(it.start, now)).coerceAtLeast(Duration.ZERO).inWholeMinutes
        }
        return AnalyticsFromNow(
            bookedMinutes = bookedAhead,
            scheduledValue = upcoming.finalPriceSum(),
            scheduled = upcoming.size,
        )
    }

    private fun serviceTotals(visits: List<AnalyticsCompletedVisit>): List<AnalyticsServiceTotal> {
        return visits
            .flatMap { it.finalServices }
            .groupBy { it.serviceId }
            .map { (serviceId, lines) ->
                AnalyticsServiceTotal(
                    serviceId = serviceId,
                    completed = lines.sumOf { it.count },
                    revenue = lines.sumOf { it.priceUnscaled * it.count },
                )
            }
            .sortedBy { it.serviceId.toString() }
    }

    private fun requestTotals(requests: List<AnalyticsRequest>): AnalyticsRequestTotals {
        val answered = requests.filter { it.status in ANSWERED }
        val responseTimes = answered.mapNotNull { request -> request.resolvedAt?.let { it - request.createdAt } }
        return AnalyticsRequestTotals(
            created = requests.size,
            pending = requests.count { it.status == AppointmentRequestStatus.PENDING },
            answered = answered.size,
            answeredWithinHour = responseTimes.count { it <= 1.hours },
            responseMinutes = responseTimes.map { responseBucket(it.inWholeMinutes) }.toBuckets(),
        )
    }

    private fun AnalyticsAppointment.upsell(): Long {
        return (finalPrice - basePrice).coerceAtLeast(0)
    }

    private fun AnalyticsAppointment.isLastMinuteCancellation(): Boolean {
        val cancelledAt = resolvedAt ?: return false
        return status == AppointmentStatus.CANCELLED && start - cancelledAt < LAST_MINUTE
    }

    private fun AnalyticsAppointment.leadTimeBucket(): Int {
        val bookedAt = requestedAt ?: createdAt
        return (start - bookedAt).inWholeDays.coerceIn(0, OVER_MAX_LEAD_DAYS.toLong()).toInt()
    }

    private fun responseBucket(minutes: Long): Int {
        val bucket = when {
            minutes < MINUTE_BUCKETS_END -> minutes
            minutes < FIVE_MINUTE_BUCKETS_END -> minutes - (minutes - MINUTE_BUCKETS_END) % FIVE_MINUTES
            minutes < HOUR_BUCKETS_END -> minutes - minutes % HOUR_MINUTES
            else -> HOUR_BUCKETS_END
        }
        return bucket.coerceAtLeast(0).toInt()
    }

    private fun List<AnalyticsAppointment>.withStatus(status: AppointmentStatus): List<AnalyticsAppointment> {
        return filter { it.status == status }
    }

    private fun List<AnalyticsAppointment>.booked(): List<AnalyticsAppointment> {
        return filter { it.status in BOOKED }
    }

    private fun List<AnalyticsAppointment>.finalPriceSum(): Long {
        return sumOf { it.finalPrice }
    }

    private fun List<Int>.toBuckets(): List<AnalyticsBucket> {
        return groupingBy { it }.eachCount().toSortedMap().map { (start, count) -> AnalyticsBucket(start, count) }
    }

    private fun Instant.localDate(): LocalDate {
        return toLocalDateTime(timeZone).date
    }

    private data class DayKey(val day: LocalDate, val employeeId: Uuid)

    private companion object {
        val LOST = setOf(AppointmentStatus.CANCELLED, AppointmentStatus.NO_SHOW)
        val BOOKED = setOf(AppointmentStatus.SCHEDULED, AppointmentStatus.COMPLETED)
        val ANSWERED = setOf(AppointmentRequestStatus.APPROVED, AppointmentRequestStatus.DECLINED)
        val LAST_MINUTE = 24.hours
        const val OVER_MAX_LEAD_DAYS = 61
        const val MINUTE_BUCKETS_END = 60L
        const val FIVE_MINUTE_BUCKETS_END = 240L
        const val HOUR_BUCKETS_END = 2880L
        const val FIVE_MINUTES = 5L
        const val HOUR_MINUTES = 60L
    }
}
