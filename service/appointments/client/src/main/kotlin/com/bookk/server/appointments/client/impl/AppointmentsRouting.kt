package com.bookk.server.appointments.client.impl

import io.ktor.resources.Resource
import kotlin.uuid.Uuid

object AppointmentsRouting {
    @Resource("api")
    class Api {
        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/export")
            class Export(val parent: Internal = Internal()) {
                @Resource("/appointments/{userId}")
                class User(val parent: Export = Export(), val userId: Uuid)

                @Resource("/appointments/business/{businessId}")
                class Business(val parent: Export = Export(), val businessId: Uuid)
            }

            @Resource("/bookings/business/{businessId}/employee/{employeeId}")
            class EmployeeBookings(val parent: Internal = Internal(), val businessId: Uuid, val employeeId: Uuid)
        }
    }
}
