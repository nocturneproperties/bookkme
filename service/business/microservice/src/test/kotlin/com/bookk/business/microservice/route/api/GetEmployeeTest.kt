package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.operation.GetEmployee
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.mockk
import library.permissions.EmployeeAccessSuspended
import library.permissions.PermissionErrorCodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class GetEmployeeTest {

    private fun ApplicationTestBuilder.serve(useCase: GetEmployee, userId: Uuid?) {
        setupApplication(
            extension = {
                install(Authentication) {
                    if (userId == null) {
                        bearer { authenticate { null } }
                    } else {
                        provider {
                            authenticate { it.principal(AppPrincipal(Uuid.random(), userId, Uuid.random())) }
                        }
                    }
                }
            },
            diModule = module { single { useCase } },
            routeUnderTest = { employeeCrud() },
        )
    }

    private fun employeeResource(businessId: Uuid, id: Uuid): Api.Employee.Id {
        return Api.Employee.Id(Api.Employee(businessId = businessId), id)
    }

    @Test
    fun `should return the employee by id`() = routeTest {
        given()
        val useCase: GetEmployee = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val employee = Employee.stub(businessId = businessId, label = "Senior stylist")
        coEvery { useCase.invoke(userId, businessId, employee.id) } returns Result.success(employee)
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(employeeResource(businessId, employee.id))

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(employee, response.body<Employee>())
    }

    @Test
    fun `should return not found when the business has no such employee`() = routeTest {
        given()
        val useCase: GetEmployee = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(GetEmployee.Error.NotFound())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(employeeResource(businessId, id))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_EMPLOYEE_NOT_EXISTS, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return not found when the caller cannot view employees`() = routeTest {
        given()
        val useCase: GetEmployee = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(Error.OperationNotAllowed())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(employeeResource(businessId, id))

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `should return forbidden with a distinct code when the caller is suspended`() = routeTest {
        given()
        val useCase: GetEmployee = mockk()
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val id = Uuid.random()
        coEvery { useCase.invoke(userId, businessId, id) } returns Result.failure(EmployeeAccessSuspended())
        serve(useCase, userId)

        whenn()
        val response = createTestClient().get(employeeResource(businessId, id))

        then()
        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals(PermissionErrorCodes.EMPLOYEE_ACCESS_SUSPENDED, response.body<SimpleServerError>().errorCode)
    }

    @Test
    fun `should return unauthorized when getting an employee without authentication`() = routeTest {
        given()
        val useCase: GetEmployee = mockk()
        serve(useCase, userId = null)

        whenn()
        val response = createTestClient().get(employeeResource(Uuid.random(), Uuid.random()))

        then()
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }
}
