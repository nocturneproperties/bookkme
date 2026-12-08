package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.operation.GetAnalyticsDays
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
         * Description: Per-day totals for the business app's analytics, one row per employee per local day (in the business time zone) that has an appointment or a request. from and to are local dates, both inclusive, at most 92 days apart, and may include future days. An appointment counts on the date of its start, a request on the date it was created. The owner gets every employee's rows, an employee only their own. Amounts are unscaled integers in the business currency, with the business currency and its scale given once in the response. earned is the final price of completed visits, lost of cancelled and no-show ones, scheduledValue of scheduled ones; the final price is the price adjustment when there is one, else the sum of the booked services, and upsellValue adds what a completed visit's final price exceeds that sum by. bookedMinutes covers scheduled and completed appointments, and fromNow (today's row only) holds the booked minutes after now and the scheduled appointments starting from now. leadTimeDays buckets whole days from the booking request (or the creation) to the start, 61 meaning over 60; completedByHour lists only hours with visits. services totals the completed visits per service from the adjustment's services when it has any, else the booked ones, at their listed price times count. requests is absent for days older than 60 days, since requests are deleted 60 days after their slot; its responseMinutes buckets the minutes from a request to its approval or decline by their first minute, per minute below 60, per 5 minutes below 240, per hour below 2880, and 2880 for anything longer. Rows without timestamps from before 0.23.0 count only where their times are known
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
    }
}
