package com.bookk.appointments.microservice.route.api

import com.bookk.appointments.domain.api.entity.AppointmentCancellation
import com.bookk.appointments.domain.api.entity.AppointmentHistoryFilter
import com.bookk.appointments.domain.api.entity.AppointmentUpdate
import com.bookk.appointments.domain.api.entity.EmployeeReassignment
import com.bookk.appointments.domain.api.entity.HistoryDates
import com.bookk.appointments.domain.api.entity.HistoryOrder
import com.bookk.appointments.domain.api.entity.InstantAppointmentDraft
import com.bookk.appointments.domain.api.operation.CancelAppointment
import com.bookk.appointments.domain.api.operation.CompleteAppointment
import com.bookk.appointments.domain.api.operation.CreateAppointment
import com.bookk.appointments.domain.api.operation.CreateInstantAppointment
import com.bookk.appointments.domain.api.operation.GetAppointment
import com.bookk.appointments.domain.api.operation.GetAppointmentHistory
import com.bookk.appointments.domain.api.operation.GetAppointmentsForDate
import com.bookk.appointments.domain.api.operation.GetBookingByReference
import com.bookk.appointments.domain.api.operation.GetClientAppointmentStats
import com.bookk.appointments.domain.api.operation.MarkAppointmentNoShow
import com.bookk.appointments.domain.api.operation.ReassignEmployeeBookings
import com.bookk.appointments.domain.api.operation.UpdateAppointment
import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.appointments.microservice.route.api.model.AppointmentRequestId
import com.bookk.appointments.microservice.route.api.model.CompleteAppointmentRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.get
import io.ktor.server.resources.post
import io.ktor.server.resources.put
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.application

fun Routing.appointment() {
    authenticate {
        /**
         * Move an employee's bookings to another employee
         *
         * Summary: Move an employee's bookings to another employee
         * Description: Moves every upcoming scheduled appointment and pending request of one employee in this business to another, for example when the first one leaves. Works for any employee, whether active, suspended, removed or with an erased account. Each booking is moved only if it fits the new employee's schedule and the business schedule, ends before the new employee leaves the business, and the new employee is free at that time; bookings are checked in date order, so one just moved counts against the later ones, while requests never block each other. Bookings that do not fit stay with the first employee and are listed with the error code that kept them, nothing is cancelled. The client, the new employee and the previous one are told about each moved booking, the caller excepted. Needs the appointments update grant, an employee moving their own bookings needs it too
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.domain.api.entity.EmployeeReassignment]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.ReassignmentResult] How many appointments and requests were moved, and the ones that were not, each with the error code of its reason<br>EMPLOYEE_LEAVING (300042) The employee leaves the business before this time<br>BUSINESS_DATE_NOT_ALLOWED (300003) The business does not work on this date<br>BUSINESS_TIME_NOT_ALLOWED (300002) This time is outside the business working hours<br>EMPLOYEE_DATE_NOT_ALLOWED (300027) The employee does not work on this date<br>EMPLOYEE_TIME_NOT_ALLOWED (300028) This time is outside the employee working hours<br>EMPLOYEE_BUSY (300032) The employee already has a booking at this time
         * Response: 401 application/x-protobuf Authentication required
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Business not found, caller lacks the appointments update grant, or the new employee is missing<br>BUSINESS_EMPLOYEE_NOT_EXISTS (200024) Employee with this id is missing
         * Response: 409 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The bookings changed while they were being moved<br>TRANSACTION_CONFLICT (900001) The request conflicted with concurrent changes, retry it
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Move bookings errors<br>REASSIGN_SAME_EMPLOYEE (300041) Bookings can only be moved to another employee<br>BUSINESS_EMPLOYEE_SUSPENDED (200033) Employee is suspended and cannot be booked
         * See: docs/operations/appointments/reassign-employee-bookings.md
         */
        post<Api.Appointment.Reassign> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<EmployeeReassignment>()
            val reassign by application.injectScoped<ReassignEmployeeBookings>(AppointmentsScope)

            call.respondWith(reassign(userId = principal.userId, businessId = it.businessId, reassignment = body))
        }

        /**
         * Get appointment by id
         *
         * Summary: Get appointment by id
         * Description: Get an appointment by its id with the appointments view grant for its business
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Appointment entity
         * Response: 401 application/x-protobuf Authentication required
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 404 text/plain Appointment not found or caller lacks the appointments view grant for its business
         */
        get<Api.Appointment.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getAppointment by application.injectScoped<GetAppointment>(AppointmentsScope)

            call.respondWith(getAppointment(userId = principal.userId, appointmentId = it.id))
        }

        /**
         * Update appointment
         *
         * Summary: Update appointment
         * Description: Edit a scheduled, completed or no-show appointment within its 7-day edit window - date, note, assigned employee and services. Changing the date or employee reopens it as scheduled and clears the previous checkout adjustment. Other edits preserve the recorded outcome and checkout. Cancelled appointments are terminal and require a new booking. Unresolved appointments cannot be edited. The body carries only ids, the employee and any newly added service are resolved from the business service, a service already on the appointment keeps its stored price. The client and business always stay those of the stored appointment. A new date, employee or duration must fit both the business schedule and that employee's schedule
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentUpdate]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Updated appointment entity
         * Response: 422 application/x-protobuf [com.bookk.appointments.domain.api.entity.BookingServerError] Errors of a booking that does not fit<br>EMPLOYEE_BUSY lists in conflicts the start and end of every booking of the employee in the way, ordered by start, and in breakMinutes the break kept around each booking<br>BUSINESS_TIME_NOT_ALLOWED and EMPLOYEE_TIME_NOT_ALLOWED list in workingHours the business or employee working hours of the requested date, in the business time zone<br>Apps that decode SimpleServerError still read errorCode and message<br>Update appointment errors<br>EMPLOYEE_LEAVING (300042) The employee leaves the business before this time<br>BUSINESS_DATE_NOT_ALLOWED (300003) The business does not work on this date<br>BUSINESS_TIME_NOT_ALLOWED (300002) This time is outside the business working hours<br>EMPLOYEE_DATE_NOT_ALLOWED (300027) The employee does not work on this date<br>EMPLOYEE_TIME_NOT_ALLOWED (300028) This time is outside the employee working hours<br>DATE_IN_PAST (300012) Appointment date is in the past<br>ALREADY_CANCELLED (300005) Appointment already cancelled<br>SERVICE_SELECTION_INVALID (300024) Services must be a non-empty list of distinct services with positive counts<br>BUSINESS_QUOTE_SERVICE_NOT_FOUND (200013) One or more services not found<br>BUSINESS_EMPLOYEE_SUSPENDED (200033) Employee is suspended and cannot be booked<br>APPOINTMENT_EDIT_WINDOW_CLOSED (300026) Appointment ended more than 7 days ago and can no longer be changed<br>EMPLOYEE_BUSY (300032) The employee already has a booking at this time
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Assigned employee not found<br>BUSINESS_EMPLOYEE_NOT_EXISTS (200024) Employee with this id is missing
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 409 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The appointment changed while it was being rescheduled<br>TRANSACTION_CONFLICT (900001) The request conflicted with concurrent changes, retry it
         * See: docs/operations/appointments/update-appointment.md
         */
        put<Api.Appointment.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<AppointmentUpdate>()
            if (it.id != body.id) {
                call.respond(HttpStatusCode.BadRequest, "Invalid request")
            } else {
                val updateAppointment by application.injectScoped<UpdateAppointment>(AppointmentsScope)

                call.respondWith(
                    updateAppointment(
                        userId = principal.userId,
                        update = body,
                    ),
                )
            }
        }
        /**
         * Get appointments for specific date
         *
         * Summary: Get appointments for specific date
         * Description: Get appointments of a business for a date, optionally only those assigned to the employee with the given employeeId
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/protobuf [com.bookk.appointments.domain.api.entity.Appointment]+ List of appointments
         * Response: 403 application/protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business - BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034)
         */
        get<Api.Appointments> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getAppointments by application.injectScoped<GetAppointmentsForDate>(AppointmentsScope)

            call.respondWith(getAppointments(principal.userId, it.businessId, it.date, it.employeeId))
        }

        /**
         * Get client appointment stats
         *
         * Summary: Get client appointment stats
         * Description: How many appointments the business's client with this clientId has, in any status except cancelled (scheduled, completed, no-show and unresolved), and how many of them are no-shows. Stored and updated with every appointment change, so the read costs the same for any history. A client without appointments, or an id that isn't a client of this business, gets zeros
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.ClientAppointmentStats] The client's appointment and no-show counts
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller has no appointments view permission in this business
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        get<Api.Appointment.ClientStats> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getClientAppointmentStats by application.injectScoped<GetClientAppointmentStats>(AppointmentsScope)

            call.respondWith(getClientAppointmentStats(principal.userId, it.businessId, it.clientId))
        }

        /**
         * Get appointments history
         *
         * Summary: Get appointments history
         * Description: Get one page of the business's appointments history, optionally filtered by a query matching the client's whole name (ignoring case) or part of a service name. Filter by clientId (the business's client id), employeeId, reference (the appointment's seven-digit booking reference), one or more status (repeat the parameter), and from and to (inclusive dates in the business time zone, compared with the appointment's start). Pass order NEWEST_FIRST (default) or SOONEST_FIRST, limit (1 to 100, default 50) and, for the next page, the previous page's nextCursor as cursor with the same filters; the last page has no nextCursor
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentPage] Page of appointments
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] History errors<br>PAGE_LIMIT_INVALID (900003) Page limit must be from 1 to 100<br>PAGE_CURSOR_INVALID (900004) Page cursor is invalid, start from the first page<br>HISTORY_DATE_RANGE_INVALID (300034) The last date is before the first date
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller has no appointments view permission in this business, or dates were given for a business that doesn't take appointments
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        get<Api.AppointmentHistory> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getHistory by application.injectScoped<GetAppointmentHistory>(AppointmentsScope)

            call.respondWith(
                getHistory(
                    userId = principal.userId,
                    businessId = it.businessId,
                    filter = AppointmentHistoryFilter(
                        clientId = it.clientId,
                        employeeId = it.employeeId,
                        statuses = it.status.toSet(),
                        dates = HistoryDates(from = it.from, to = it.to),
                        query = it.query,
                        reference = it.reference,
                        order = it.order ?: HistoryOrder.NEWEST_FIRST,
                    ),
                    limit = it.limit,
                    cursor = it.cursor,
                ),
            )
        }

        /**
         * Get booking by reference
         *
         * Summary: Get booking by reference
         * Description: Find the business's booking with a seven-digit reference (1000000 to 9999999), as the client or the business quotes it on the phone or in a dispute. Every appointment and request gets a reference unique within its business when it is booked, and an appointment approved from a request keeps the request's reference. In any status, appointments holds the appointment with the reference and requests the request with it, each list empty or with one item; both have one when the appointment was approved from that request. A pending request's conflicts lists the scheduled appointments blocking its approval, as in the request history. Needs the appointments view grant for the business
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.BookingByReference] The appointment and the request with this reference
         * Response: 401 application/x-protobuf Authentication required
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * Response: 404 text/plain No booking of the business has this reference, or the caller lacks the appointments view grant for the business
         */
        get<Api.Appointment.Reference> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getBooking by application.injectScoped<GetBookingByReference>(AppointmentsScope)

            call.respondWith(getBooking(principal.userId, it.businessId, it.reference))
        }

        /**
         * Create appointment
         *
         * Summary: Create appointment
         * Description: Approve a pending request into an appointment. The slot must fit both the business schedule and the requested employee's current schedule, where a working range whose end is at or before its start runs past midnight
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.microservice.route.api.model.AppointmentRequestId]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Created appointment entity
         * Response: 422 application/x-protobuf [com.bookk.appointments.domain.api.entity.BookingServerError] Errors of a booking that does not fit<br>EMPLOYEE_BUSY lists in conflicts the start and end of every booking of the employee in the way, ordered by start, and in breakMinutes the break kept around each booking<br>BUSINESS_TIME_NOT_ALLOWED and EMPLOYEE_TIME_NOT_ALLOWED list in workingHours the business or employee working hours of the requested date, in the business time zone<br>Apps that decode SimpleServerError still read errorCode and message<br>Create appointment errors<br>EMPLOYEE_LEAVING (300042) The employee leaves the business before this time<br>BUSINESS_DATE_NOT_ALLOWED (300003) The business does not work on this date<br>BUSINESS_TIME_NOT_ALLOWED (300002) This time is outside the business working hours<br>EMPLOYEE_DATE_NOT_ALLOWED (300027) The employee does not work on this date<br>EMPLOYEE_TIME_NOT_ALLOWED (300028) This time is outside the employee working hours<br>DATE_IN_PAST (300012) Appointment date is in the past<br>REQUEST_ALREADY_DECLINED (300007) Appointment request already declined<br>REQUEST_ALREADY_APPROVED (300008) Appointment request already approved<br>BUSINESS_EMPLOYEE_SUSPENDED (200033) Employee is suspended and cannot be booked<br>EMPLOYEE_BUSY (300032) The employee already has a booking at this time
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Requested employee not found<br>BUSINESS_EMPLOYEE_NOT_EXISTS (200024) Employee with this id is missing
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/create-appointment-from-request.md
         */
        post<Api.Appointment> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<AppointmentRequestId>()
            val createAppointment by application.injectScoped<CreateAppointment>(AppointmentsScope)

            call.respondWith(
                createAppointment(
                    userId = principal.userId,
                    appointmentRequestId = body.requestId,
                ),
            )
        }

        /**
         * Create instant appointment
         *
         * Summary: Create instant appointment
         * Description: An employee books a client of the business straight into a schedule, without a request. A caller with the appointments update grant may book any employee of the business, a caller with only the view grant only themselves. The body names the business, the employee, an existing client of the business, the services with counts, the date, a note and the quote token for those services. The employee, client and services are resolved from the business, and the quote token is spent once. The slot must fit both the business schedule and the employee's schedule
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.domain.api.entity.InstantAppointmentDraft]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Created appointment entity
         * Response: 400 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Create instant appointment errors<br>PRICE_CHANGED (300013) While booking, price for services has been changed, refresh<br>DURATION_CHANGED (300017) While booking, duration for services has been changed, refresh<br>SERVICES_VALIDATION_FAILED (300014) The offer is invalid or does not match the requested services
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Create instant appointment errors<br>BUSINESS_EMPLOYEE_NOT_EXISTS (200024) Employee with this id is missing<br>BUSINESS_CLIENT_NOT_EXISTS (200006) Client not found<br>Also returned when the caller may not book into that employee's schedule, business settings are missing, or the client or their account was deleted
         * Response: 422 application/x-protobuf [com.bookk.appointments.domain.api.entity.BookingServerError] Errors of a booking that does not fit<br>EMPLOYEE_BUSY lists in conflicts the start and end of every booking of the employee in the way, ordered by start, and in breakMinutes the break kept around each booking<br>BUSINESS_TIME_NOT_ALLOWED and EMPLOYEE_TIME_NOT_ALLOWED list in workingHours the business or employee working hours of the requested date, in the business time zone<br>Apps that decode SimpleServerError still read errorCode and message<br>Create instant appointment errors<br>EMPLOYEE_LEAVING (300042) The employee leaves the business before this time<br>BUSINESS_DATE_NOT_ALLOWED (300003) The business does not work on this date<br>BUSINESS_TIME_NOT_ALLOWED (300002) This time is outside the business working hours<br>EMPLOYEE_DATE_NOT_ALLOWED (300027) The employee does not work on this date<br>EMPLOYEE_TIME_NOT_ALLOWED (300028) This time is outside the employee working hours<br>DATE_IN_PAST (300012) Appointment date is in the past<br>QUOTE_TOKEN_ALREADY_USED (300016) This offer was already used for a booking, get a new offer<br>OFFER_EXPIRED (300040) The offer expired, get a new offer<br>SERVICE_SELECTION_INVALID (300024) Services must be a non-empty list of distinct services with positive counts<br>BUSINESS_QUOTE_SERVICE_NOT_FOUND (200013) One or more services not found<br>BUSINESS_EMPLOYEE_SUSPENDED (200033) Employee is suspended and cannot be booked<br>EMPLOYEE_BUSY (300032) The employee already has a booking at this time
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/create-appointment-instant.md
         */
        post<Api.Appointment.Instant> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<InstantAppointmentDraft>()
            val createInstantAppointment by application.injectScoped<CreateInstantAppointment>(AppointmentsScope)

            call.respondWith(createInstantAppointment(userId = principal.userId, draft = body))
        }

        /**
         * Cancel appointment
         *
         * Summary: Cancel appointment
         * Description: Cancel a scheduled, completed or no-show appointment within its 7-day edit window with a specific reason. Cancellation is terminal and requires a new booking to correct. Unresolved appointments cannot be cancelled
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.domain.api.entity.AppointmentCancellation]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Canceled appointment
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Cancel appointment errors<br>ALREADY_CANCELLED (300005) Appointment already canceled<br>APPOINTMENT_EDIT_WINDOW_CLOSED (300026) Appointment ended more than 7 days ago and can no longer be changed
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/cancel-appointment.md
         */
        post<Api.Appointment.Cancel> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<AppointmentCancellation>()
            if (it.id != body.id) {
                call.respond(HttpStatusCode.BadRequest, "Invalid request")
            } else {
                val cancelAppointment by application.injectScoped<CancelAppointment>(AppointmentsScope)

                call.respondWith(
                    cancelAppointment(
                        userId = principal.userId,
                        cancellation = body,
                    ),
                )
            }
        }

        /**
         * Mark appointment as no-show
         *
         * Summary: Mark appointment as no-show
         * Description: Mark a started scheduled or completed appointment as missed by the client
         * Tag: appointment
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Appointment marked as no-show
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Mark appointment as no-show errors<br>ALREADY_CANCELLED (300005) Appointment already cancelled<br>NOT_STARTED (300018) Appointment has not started yet<br>APPOINTMENT_EDIT_WINDOW_CLOSED (300026) Appointment ended more than 7 days ago and can no longer be changed
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/mark-appointment-no-show.md
         */
        post<Api.Appointment.NoShow> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val markAppointmentNoShow by application.injectScoped<MarkAppointmentNoShow>(AppointmentsScope)

            call.respondWith(markAppointmentNoShow(userId = principal.userId, appointmentId = it.id))
        }

        /**
         * Complete appointment
         *
         * Summary: Complete appointment
         * Description: Mark a started scheduled appointment as completed by the caller. An already completed appointment keeps its status and completer. The optional body attaches a price adjustment (final charged price, additional catalog services resolved by id with a count each, optional reason) to the completed appointment, replacing any previous one
         * Tag: appointment
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.appointments.microservice.route.api.model.CompleteAppointmentRequest]
         * Response: 200 application/x-protobuf [com.bookk.appointments.domain.api.entity.Appointment] Completed appointment
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Complete appointment errors<br>ALREADY_CANCELLED (300005) Appointment already cancelled<br>NOT_STARTED (300018) Appointment has not started yet<br>PRICE_ADJUSTMENT_NEGATIVE_PRICE (300021) Adjusted price must not be negative<br>PRICE_ADJUSTMENT_CURRENCY_MISMATCH (300022) Adjusted price currency must match the appointment currency<br>PRICE_ADJUSTMENT_REASON_TOO_LONG (300023) Price adjustment reason is too long<br>SERVICE_SELECTION_INVALID (300024) Additional services must be distinct services with positive counts, at most 100 in total<br>BUSINESS_QUOTE_SERVICE_NOT_FOUND (200013) One or more additional services not found<br>APPOINTMENT_EDIT_WINDOW_CLOSED (300026) Appointment ended more than 7 days ago and can no longer be changed
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/appointments/complete-appointment.md
         */
        post<Api.Appointment.Complete> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<CompleteAppointmentRequest>()
            val completeAppointment by application.injectScoped<CompleteAppointment>(AppointmentsScope)

            call.respondWith(
                completeAppointment(
                    userId = principal.userId,
                    appointmentId = it.id,
                    priceAdjustment = body.priceAdjustment,
                ),
            )
        }
    }
}
