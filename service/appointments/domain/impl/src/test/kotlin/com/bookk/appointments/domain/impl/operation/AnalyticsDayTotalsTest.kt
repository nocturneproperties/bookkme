package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.AnalyticsAppointment
import com.bookk.appointments.domain.api.entity.AnalyticsBucket
import com.bookk.appointments.domain.api.entity.AnalyticsCompletedVisit
import com.bookk.appointments.domain.api.entity.AnalyticsFromNow
import com.bookk.appointments.domain.api.entity.AnalyticsRequest
import com.bookk.appointments.domain.api.entity.AnalyticsRequestTotals
import com.bookk.appointments.domain.api.entity.AnalyticsServiceLine
import com.bookk.appointments.domain.api.entity.AnalyticsServiceTotal
import com.bookk.appointments.domain.api.entity.AppointmentRequestStatus
import com.bookk.appointments.domain.api.entity.AppointmentStatus
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AnalyticsDayTotalsTest {

    private class SutFixture {
        val timeZone = TimeZone.of("Europe/Kyiv")
        val today = LocalDate(2026, 3, 10)
        val now: Instant = Instant.parse("2026-03-10T12:00:00+02:00")
        val dayStart: Instant = Instant.parse("2026-03-09T00:00:00+02:00")
        val employeeId: Uuid = Uuid.random()
        val sut = AnalyticsDayTotals(timeZone = timeZone, now = now, requestHistoryStart = LocalDate(2026, 3, 1))
    }

    @Test
    fun `should count the appointments of a day by status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            AppointmentStatus.COMPLETED,
            AppointmentStatus.COMPLETED,
            AppointmentStatus.CANCELLED,
            AppointmentStatus.NO_SHOW,
            AppointmentStatus.UNRESOLVED,
            AppointmentStatus.SCHEDULED,
        ).map { AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = fixture.dayStart, status = it) }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(LocalDate(2026, 3, 9), day.day)
        assertEquals(fixture.employeeId, day.employeeId)
        assertEquals(2, day.completed)
        assertEquals(1, day.cancelled)
        assertEquals(1, day.noShow)
        assertEquals(1, day.unresolved)
        assertEquals(1, day.scheduled)
    }

    @Test
    fun `should give one row per employee and local day ordered by day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val other = Uuid.random()
        val appointments = listOf(
            AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = fixture.dayStart + 1.days),
            AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = fixture.dayStart),
            AnalyticsAppointment.stub(employeeId = other, start = fixture.dayStart + 3.hours),
        )

        whenn()
        val days = fixture.sut.build(appointments, emptyList(), emptyList())

        then()
        assertEquals(
            listOf(
                LocalDate(2026, 3, 9) to setOf(fixture.employeeId, other),
                LocalDate(2026, 3, 10) to setOf(fixture.employeeId),
            ),
            days.groupBy { it.day }.map { (day, rows) -> day to rows.map { it.employeeId }.toSet() },
        )
    }

    @Test
    fun `should put an appointment on the business's local date of its start`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val lateUtcEvening = Instant.parse("2026-03-08T23:30:00Z")

        whenn()
        val day = fixture.sut.build(listOf(AnalyticsAppointment.stub(start = lateUtcEvening)), emptyList(), emptyList())

        then()
        assertEquals(LocalDate(2026, 3, 9), day.single().day)
    }

    @Test
    fun `should add the final prices to earned, lost and scheduled value by status`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            AppointmentStatus.COMPLETED to 1000L,
            AppointmentStatus.COMPLETED to 250L,
            AppointmentStatus.CANCELLED to 300L,
            AppointmentStatus.NO_SHOW to 400L,
            AppointmentStatus.SCHEDULED to 700L,
            AppointmentStatus.UNRESOLVED to 900L,
        ).map { (status, price) ->
            AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = fixture.dayStart, status = status)
                .copy(basePrice = 1, finalPrice = price)
        }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(1250, day.earned)
        assertEquals(700, day.lost)
        assertEquals(700, day.scheduledValue)
    }

    @Test
    fun `should count only a final price above the base price of a completed visit as upsell`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            AppointmentStatus.COMPLETED to (1000L to 1500L),
            AppointmentStatus.COMPLETED to (1000L to 800L),
            AppointmentStatus.COMPLETED to (1000L to 1000L),
            AppointmentStatus.NO_SHOW to (1000L to 1200L),
        ).map { (status, prices) ->
            AnalyticsAppointment.stub(start = fixture.dayStart, status = status)
                .copy(employeeId = fixture.employeeId, basePrice = prices.first, finalPrice = prices.second)
        }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(500, day.upsellValue)
        assertEquals(1, day.upsellVisits)
    }

    @Test
    fun `should add the minutes of scheduled and completed appointments as booked`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            AppointmentStatus.SCHEDULED to 30.minutes,
            AppointmentStatus.COMPLETED to 90.minutes,
            AppointmentStatus.CANCELLED to 60.minutes,
            AppointmentStatus.NO_SHOW to 60.minutes,
        ).map { (status, length) ->
            AnalyticsAppointment.stub(
                employeeId = fixture.employeeId,
                start = fixture.dayStart,
                end = fixture.dayStart + length,
                status = status,
            )
        }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(120, day.bookedMinutes)
    }

    @Test
    fun `should give today's booked time, scheduled value and count from now on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val now = fixture.now
        val appointments = listOf(
            AnalyticsAppointment.stub(
                start = now - 30.minutes,
                end = now + 15.minutes,
                status = AppointmentStatus.SCHEDULED,
            )
                .copy(finalPrice = 100),
            AnalyticsAppointment.stub(start = now + 1.hours, end = now + 2.hours, status = AppointmentStatus.SCHEDULED)
                .copy(finalPrice = 500),
            AnalyticsAppointment.stub(start = now + 3.hours, end = now + 4.hours, status = AppointmentStatus.CANCELLED),
            AnalyticsAppointment.stub(start = now - 3.hours, end = now - 2.hours, status = AppointmentStatus.COMPLETED),
        ).map { it.copy(employeeId = fixture.employeeId) }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(fixture.today, day.day)
        assertEquals(AnalyticsFromNow(bookedMinutes = 75, scheduledValue = 500, scheduled = 1), day.fromNow)
    }

    @Test
    fun `should give no from-now totals on other days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val tomorrow = AnalyticsAppointment.stub(start = fixture.now + 1.days)

        whenn()
        val day = fixture.sut.build(listOf(tomorrow), emptyList(), emptyList()).single()

        then()
        assertNull(day.fromNow)
    }

    @Test
    fun `should count the appointments booked online`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            AnalyticsAppointment.stub(start = fixture.dayStart, requestedAt = fixture.dayStart - 2.days),
            AnalyticsAppointment.stub(start = fixture.dayStart, requestedAt = null),
        ).map { it.copy(employeeId = fixture.employeeId) }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(1, day.onlineCount)
    }

    @Test
    fun `should count cancellations resolved less than a day before the start as last-minute`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val start = fixture.dayStart + 10.hours
        val appointments = listOf(
            start - 23.hours,
            start - 24.hours,
            start + 1.hours,
            null,
        ).map {
            AnalyticsAppointment.stub(
                employeeId = fixture.employeeId,
                start = start,
                status = AppointmentStatus.CANCELLED,
                resolvedAt = it,
            )
        } + AnalyticsAppointment.stub(
            employeeId = fixture.employeeId,
            start = start,
            status = AppointmentStatus.NO_SHOW,
            resolvedAt = start - 1.hours,
        )

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(2, day.lastMinuteCancellations)
    }

    @Test
    fun `should bucket the lead time in whole days from the request or else the creation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val start = fixture.dayStart + 12.hours
        val appointments = listOf(
            AnalyticsAppointment.stub(
                start = start,
                createdAt = start - 10.days,
                requestedAt = start - 2.days - 1.hours,
            ),
            AnalyticsAppointment.stub(start = start, createdAt = start - 2.days, requestedAt = null),
            AnalyticsAppointment.stub(start = start, createdAt = start - 5.hours),
            AnalyticsAppointment.stub(start = start, createdAt = start + 1.hours),
            AnalyticsAppointment.stub(start = start, createdAt = start - 60.days),
            AnalyticsAppointment.stub(start = start, createdAt = start - 61.days),
            AnalyticsAppointment.stub(start = start, createdAt = start - 400.days),
        ).map { it.copy(employeeId = fixture.employeeId) }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(
            listOf(
                AnalyticsBucket(start = 0, count = 2),
                AnalyticsBucket(start = 2, count = 2),
                AnalyticsBucket(start = 60, count = 1),
                AnalyticsBucket(start = 61, count = 2),
            ),
            day.leadTimeDays,
        )
    }

    @Test
    fun `should count completed visits per local hour of their start and leave out empty hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val appointments = listOf(
            fixture.dayStart + 9.hours + 59.minutes to AppointmentStatus.COMPLETED,
            fixture.dayStart + 9.hours to AppointmentStatus.COMPLETED,
            fixture.dayStart + 14.hours to AppointmentStatus.COMPLETED,
            fixture.dayStart + 11.hours to AppointmentStatus.CANCELLED,
        ).map { (start, status) ->
            AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = start, status = status)
        }

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), emptyList()).single()

        then()
        assertEquals(listOf(AnalyticsBucket(9, 2), AnalyticsBucket(14, 1)), day.completedByHour)
    }

    @Test
    fun `should total the services of completed visits with the adjusted ones replacing the booked ones`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            val cut = Uuid.random()
            val wash = Uuid.random()
            val colour = Uuid.random()
            val visits = listOf(
                AnalyticsCompletedVisit.stub(
                    employeeId = fixture.employeeId,
                    start = fixture.dayStart,
                    booked = listOf(AnalyticsServiceLine(cut, 1000, 2)),
                ),
                AnalyticsCompletedVisit.stub(
                    employeeId = fixture.employeeId,
                    start = fixture.dayStart + 2.hours,
                    booked = listOf(AnalyticsServiceLine(colour, 5000, 1)),
                    adjusted = listOf(AnalyticsServiceLine(cut, 1200, 1), AnalyticsServiceLine(wash, 300, 3)),
                ),
            )

            whenn()
            val day = fixture.sut.build(emptyList(), visits, emptyList()).single()

            then()
            assertEquals(
                setOf(AnalyticsServiceTotal(cut, completed = 3, revenue = 3200), AnalyticsServiceTotal(wash, 3, 900)),
                day.services.toSet(),
            )
        }

    @Test
    fun `should total the requests created that day by outcome`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = fixture.dayStart + 8.hours
        val requests = listOf(
            AnalyticsRequest.stub(createdAt = created, status = AppointmentRequestStatus.PENDING),
            AnalyticsRequest.stub(
                createdAt = created,
                status = AppointmentRequestStatus.APPROVED,
                resolvedAt =
                created + 59.minutes,
            ),
            AnalyticsRequest.stub(
                createdAt = created,
                status = AppointmentRequestStatus.DECLINED,
                resolvedAt =
                created + 3.hours,
            ),
            AnalyticsRequest.stub(
                createdAt = created,
                status = AppointmentRequestStatus.APPROVED,
                resolvedAt =
                created + 1.hours,
            ),
            AnalyticsRequest.stub(
                createdAt = created,
                status = AppointmentRequestStatus.CANCELLED,
                resolvedAt =
                created + 5.minutes,
            ),
            AnalyticsRequest.stub(createdAt = created, status = AppointmentRequestStatus.APPROVED, resolvedAt = null),
        ).map { it.copy(employeeId = fixture.employeeId) }

        whenn()
        val day = fixture.sut.build(emptyList(), emptyList(), requests).single()

        then()
        assertEquals(LocalDate(2026, 3, 9), day.day)
        assertEquals(
            AnalyticsRequestTotals(
                created = 6,
                pending = 1,
                answered = 4,
                answeredWithinHour = 2,
                responseMinutes = listOf(AnalyticsBucket(59, 1), AnalyticsBucket(60, 1), AnalyticsBucket(180, 1)),
            ),
            day.requests,
        )
    }

    @Test
    fun `should bucket response times per minute, then five minutes, then hours, then over two days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = fixture.dayStart
        val responses = listOf(0, 59, 64, 65, 239, 240, 299, 2879, 2880, 10_000)
        val requests = responses.map {
            AnalyticsRequest.stub(
                employeeId = fixture.employeeId,
                createdAt = created,
                status = AppointmentRequestStatus.APPROVED,
                resolvedAt = created + it.minutes,
            )
        }

        whenn()
        val day = fixture.sut.build(emptyList(), emptyList(), requests).single()

        then()
        assertEquals(
            listOf(0 to 1, 59 to 1, 60 to 1, 65 to 1, 235 to 1, 240 to 2, 2820 to 1, 2880 to 2),
            requireNotNull(day.requests).responseMinutes.map { it.start to it.count },
        )
    }

    @Test
    fun `should give no request totals for days before the request history start`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val oldDay = Instant.parse("2026-02-28T12:00:00+02:00")
        val appointments = listOf(AnalyticsAppointment.stub(employeeId = fixture.employeeId, start = oldDay))
        val requests = listOf(AnalyticsRequest.stub(employeeId = fixture.employeeId, createdAt = oldDay))

        whenn()
        val day = fixture.sut.build(appointments, emptyList(), requests).single()

        then()
        assertNull(day.requests)
    }

    @Test
    fun `should give zero request totals for a recent day with appointments only`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val day = fixture.sut.build(
            listOf(AnalyticsAppointment.stub(start = fixture.dayStart)),
            emptyList(),
            emptyList(),
        )

        then()
        assertEquals(AnalyticsRequestTotals(0, 0, 0, 0, emptyList()), day.single().requests)
    }

    @Test
    fun `should give no rows without any data`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val days = fixture.sut.build(emptyList(), emptyList(), emptyList())

        then()
        assertEquals(emptyList<Any>(), days)
    }
}
