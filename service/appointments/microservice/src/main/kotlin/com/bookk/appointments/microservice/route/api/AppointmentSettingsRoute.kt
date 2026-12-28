package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate
import com.bookk.appointments.domain.api.operation.EditSettings
import com.bookk.appointments.domain.api.operation.GetSettings
import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.get
import io.ktor.server.resources.put
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.application

fun Routing.settings() {
    authenticate {
        /**
         * Get settings
         *
         * Summary: Get settings
         * Description: Get appointment settings
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentSettings] Settings entity
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Settings not found or user is not allowed to read them
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        get<Api.Appointment.Settings> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getSettings by application.injectScoped<GetSettings>(AppointmentsScope)

            call.respondWith(
                getSettings(
                    userId = principal.userId,
                    businessId = it.businessId,
                ),
            )
        }

        /**
         * Update settings
         *
         * Summary: Update settings
         * Description: Update appointment settings. The working schedule and day offs belong to the business and are updated through the business endpoint. clientReminders sets when clients with an account are reminded of their scheduled appointments, at most two different offsets, an empty list turns them off and no clientReminders keeps the current ones. onlineBookingPaused true stops clients from sending booking requests and looking up free slots (422 ONLINE_BOOKING_PAUSED) until it is set to false again, while staff keep booking, editing and approving as usual and pending requests stay pending; leaving it out keeps the current value. maxBookingDaysAhead limits how far ahead clients may book online, from 1 to 730 days, 730 for every business until changed. The last bookable date is today in the business time zone plus that many days, a booking request starting later is refused (422 BOOKING_TOO_FAR_AHEAD) and later dates have no free slots, while staff book on any date and requests already sent stay pending; leaving it out keeps the current value. minBookingNoticeMinutes is how many minutes before its start an online booking must be made, from 0 to 10080 (7 days), 0 for every business until changed. A booking request starting sooner is refused (422 BOOKING_TOO_SOON) and has no free slot, while staff book at any time and requests already sent stay pending; it can't be longer than maxBookingDaysAhead days, whichever of the two is changed, and leaving it out keeps the current value
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentSettingsUpdate]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentSettings] Updated settings entity
         * Response: 400 application/x-protobuf Path business id does not match body business id
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Update settings errors<br>CLIENT_REMINDERS_INVALID (300036) Choose at most two different client reminders<br>MAX_BOOKING_DAYS_AHEAD_INVALID (300045) Booking limit must be from 1 to 730 days<br>MIN_BOOKING_NOTICE_INVALID (300047) Booking notice must be from 0 to 10080 minutes and not longer than the booking limit
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Settings not found or user is not allowed to update them
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/edit-appointment-settings.md
         */
        put<Api.Appointment.Settings> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<AppointmentSettingsUpdate>()
            val editSettings by application.injectScoped<EditSettings>(AppointmentsScope)

            if (it.businessId != body.businessId) {
                call.respond(HttpStatusCode.BadRequest, "Invalid request")
            } else {
                call.respondWith(
                    editSettings(
                        userId = principal.userId,
                        update = body,
                    ),
                )
            }
        }
    }
}
