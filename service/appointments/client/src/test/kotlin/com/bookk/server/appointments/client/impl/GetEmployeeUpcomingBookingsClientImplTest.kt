package com.bookk.server.appointments.client.impl

import com.bookk.core.client.internalHttpClient
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.appointments.client.api.employee.EmployeeUpcomingBookings
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.uuid.Uuid

internal class GetEmployeeUpcomingBookingsClientImplTest {

    private class SutFixture(status: HttpStatusCode = HttpStatusCode.OK) {
        val bookings = EmployeeUpcomingBookings.stub(appointments = 3, requests = 1)
        val requestedPaths = mutableListOf<String>()
        val sut = GetEmployeeUpcomingBookingsClientImpl(
            internalHttpClient(
                engineFactory = MockEngine,
                hostnameVariable = "SERVICE_HOSTNAME",
                clientTag = "business",
                environment = { "appointments.service" },
            ) {
                addHandler { request ->
                    requestedPaths += request.url.encodedPath
                    respond(
                        content = ProtoBuf.encodeToByteArray(bookings),
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.ProtoBuf.toString()),
                    )
                }
            },
        )
    }

    @Test
    fun `should read the employee's upcoming bookings from appointments' internal route`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        val employeeId = Uuid.random()

        whenn()
        val result = fixture.sut(businessId, employeeId)

        then()
        assertEquals(fixture.bookings, result.getOrNull())
        assertEquals(
            listOf("/api/internal/bookings/business/$businessId/employee/$employeeId"),
            fixture.requestedPaths,
        )
    }

    @Test
    fun `should fail when appointments can't count the bookings`() = runUnitTest {
        given()
        val fixture = SutFixture(status = HttpStatusCode.InternalServerError)

        whenn()
        val result = fixture.sut(Uuid.random(), Uuid.random())

        then()
        assertTrue(result.isFailure)
    }
}
