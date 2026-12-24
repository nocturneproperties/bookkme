package com.bookk.appointments.microservice.route.api.internal

import com.bookk.appointments.microservice.route.AppointmentsRouting
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import com.bookk.server.appointments.client.api.employee.GetEmployeeUpcomingBookings
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetEmployeeUpcomingBookingsTest {

    private val businessId = Uuid.random()
    private val employeeId = Uuid.random()

    @Test
    fun `should return the employee's upcoming bookings`() = routeTest {
        given()
        val useCase: GetEmployeeUpcomingBookings = mockk()
        val bookings = EmployeeUpcomingBookings.stub(appointments = 4, requests = 1)
        coEvery { useCase.invoke(businessId, employeeId) } returns Result.success(bookings)
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getEmployeeUpcomingBookings() })

        whenn()
        val response = createTestClient().get(
            AppointmentsRouting.Api.Internal.EmployeeBookings(businessId = businessId, employeeId = employeeId),
        )

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(bookings, response.body<EmployeeUpcomingBookings>())
    }

    @Test
    fun `should return no bookings for an employee who has none`() = routeTest {
        given()
        val useCase: GetEmployeeUpcomingBookings = mockk()
        coEvery { useCase.invoke(businessId, employeeId) } returns Result.success(EmployeeUpcomingBookings.stub())
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getEmployeeUpcomingBookings() })

        whenn()
        val response = createTestClient().get(
            AppointmentsRouting.Api.Internal.EmployeeBookings(businessId = businessId, employeeId = employeeId),
        )

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(EmployeeUpcomingBookings.stub(), response.body<EmployeeUpcomingBookings>())
    }

    @Test
    fun `should answer 500 when the bookings can't be read`() = routeTest {
        given()
        val useCase: GetEmployeeUpcomingBookings = mockk()
        coEvery { useCase.invoke(businessId, employeeId) } returns
            Result.failure(IllegalStateException("database unreachable"))
        setupApplication(diModule = module { single { useCase } }, routeUnderTest = { getEmployeeUpcomingBookings() })

        whenn()
        val response = createTestClient().get(
            AppointmentsRouting.Api.Internal.EmployeeBookings(businessId = businessId, employeeId = employeeId),
        )

        then()
        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }
}
