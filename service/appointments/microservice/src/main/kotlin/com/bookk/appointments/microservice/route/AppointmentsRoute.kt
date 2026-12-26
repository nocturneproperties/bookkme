package com.bookk.appointments.microservice.route

import com.bookk.appointments.microservice.route.api.analytics
import com.bookk.appointments.microservice.route.api.appointment
import com.bookk.appointments.microservice.route.api.appointmentInit
import com.bookk.appointments.microservice.route.api.clientBookings
import com.bookk.appointments.microservice.route.api.featureFlags
import com.bookk.appointments.microservice.route.api.healthCheck
import com.bookk.appointments.microservice.route.api.internal.exportBusinessAppointments
import com.bookk.appointments.microservice.route.api.internal.exportUserAppointments
import com.bookk.appointments.microservice.route.api.internal.getEmployeeUpcomingBookings
import com.bookk.appointments.microservice.route.api.requests
import com.bookk.appointments.microservice.route.api.settings
import io.ktor.server.routing.Routing

fun Routing.appointmentsRoute() {
    healthCheck()
    appointmentInit()
    appointment()
    settings()
    requests()
    clientBookings()
    analytics()
    featureFlags()
    exportUserAppointments()
    exportBusinessAppointments()
    getEmployeeUpcomingBookings()
}
