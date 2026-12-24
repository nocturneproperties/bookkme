package com.bookk.appointments.microservice.route.api.internal

import com.bookk.appointments.domain.impl.di.AppointmentsScope
import com.bookk.appointments.microservice.route.AppointmentsRouting.Api
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import io.ktor.server.resources.get
import io.ktor.server.routing.Routing
import io.ktor.server.routing.application

fun Routing.getEmployeeUpcomingBookings() {
    /**
     * Count an employee's upcoming bookings
     *
     * Summary: Count an employee's upcoming bookings
     * Description: How many scheduled appointments and pending requests of the employee in the business start after now. Used by the business service to refuse suspending an employee who still has bookings
     * Tag: internal
     * Response: 200 application/x-protobuf [com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings] Upcoming appointments and pending requests of the employee
     */
    get<Api.Internal.EmployeeBookings> { bookings ->
        val getEmployeeUpcomingBookings by application.injectScoped<GetEmployeeUpcomingBookings>(AppointmentsScope)
        call.respondWith(getEmployeeUpcomingBookings(bookings.businessId, bookings.employeeId))
    }
}
