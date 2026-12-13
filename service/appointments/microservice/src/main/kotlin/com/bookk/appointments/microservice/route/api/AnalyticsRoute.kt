package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
import com.bookk.appointments.domain.api.operation.GetAnalyticsVisits
import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.resources.get
import io.ktor.server.routing.Routing
import io.ktor.server.routing.application

fun Routing.analytics() {
    authenticate {
        /**
         * Get analytics day totals
         *
         * Summary: Get analytics day totals
         * Description: Per-day totals for the business app's analytics, one row per employee per local day (in the business time zone) that has an appointment, a request created or a request expired. from and to are local dates, both inclusive, at most 92 days apart, and may include future days. An appointment counts on the date of its start. The owner gets every employee's rows, an employee only their own. Amounts are unscaled integers in the business currency, with the business currency and its scale given once in the response. earned is the final price of completed visits, lost of cancelled and no-show ones, scheduledValue of scheduled ones; the final price is the price adjustment when there is one, else the sum of the booked services, and upsellValue adds what a completed visit's final price exceeds that sum by. bookedMinutes covers scheduled and completed appointments, and fromNow (today's row only) holds the booked minutes after now and the scheduled appointments starting from now. leadTimeDays buckets whole days from the booking request (or the creation) to the start, 61 meaning over 60; completedByHour lists only hours with visits. services totals the completed visits per service from the adjustment's services when it has any, else the booked ones, at their listed price times count. requests counts the requests created that day (created) and the requests cancelled that day because their time passed without an answer (expired, not the ones the client withdrew or the business declined), so a day's requests never change once the day is over; it is absent for days older than 60 days, since requests are deleted 60 days after their slot. Rows without timestamps from before 0.23.0 count only where their times are known
         * Tag: analytics
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.AnalyticsDays] Day totals of the range
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Analytics errors<br>ANALYTICS_RANGE_INVALID (300037) The date range must not end before it starts and must span at most 92 days
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller may not read the business's analytics<br>ANALYTICS_ACCESS_DENIED (300038) Only the owner and the employees of the business can read its analytics<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The business doesn't take appointments
         */
        get<Api.Appointment.AnalyticsDays> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getAnalyticsDays by application.injectScoped<GetAnalyticsDays>(AppointmentsScope)

            call.respondWith(getAnalyticsDays(principal.userId, it.businessId, it.from, it.to))
        }

        /**
         * Get analytics client visits
         *
         * Summary: Get analytics client visits
         * Description: Every client's completed and no-show visits for the Clients screen of the business app's analytics, without names, plus the clients with a scheduled appointment that has not started (scheduledClientIds). The owner gets the whole business, an employee only visits with themselves. Each client's visits are in date order; dayDelta is the visit's local date in the business time zone as days after the previous visit of that client, the first one as days after 1970-01-01. employee is an index into employeeIds, finalPrice an unscaled integer in the business currency, with currency and scale given once, and hasAccount tells whether the visit is linked to a client account; linking, erasing or deleting an account changes it on older visits only at the next full sync, so the split by account is approximate for up to 7 days. Erased clients are listed by id like any other. Send the syncToken of the last response as since; it holds the business and the caller's scope. The response holds the full history and sets full, and the app replaces everything it holds, without since, with a token older than 7 days, with a token from another business or scope, or when clients were merged since the token. Otherwise it holds only the visits from visitsFrom (8 days before the token's local date, or earlier when a longer appointment can still change), and the app replaces its visits from that date on; older visits can no longer change. A since that doesn't decode or is dated in the future is refused, drop it to download everything again
         * Tag: analytics
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.AnalyticsVisits] Client visits
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Analytics errors<br>ANALYTICS_SYNC_TOKEN_INVALID (300039) The sync token is not one the server gave, drop it to download the full history
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller may not read the business's analytics<br>ANALYTICS_ACCESS_DENIED (300038) Only the owner and the employees of the business can read its analytics<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The business doesn't take appointments
         */
        get<Api.Appointment.AnalyticsVisits> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getAnalyticsVisits by application.injectScoped<GetAnalyticsVisits>(AppointmentsScope)

            call.respondWith(getAnalyticsVisits(principal.userId, it.businessId, it.since))
        }
    }
}
