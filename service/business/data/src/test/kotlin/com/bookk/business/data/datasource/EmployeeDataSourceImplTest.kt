package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessDashboardTable
import com.bookk.business.data.orm.table.BusinessDayOffTable
import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.business.data.orm.table.BusinessPermissionGrantsTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.BusinessWorkingHoursTable
import com.bookk.business.data.orm.table.EmployeeCanProvideServiceTable
import com.bookk.business.data.orm.table.EmployeeDayOffTable
import com.bookk.business.data.orm.table.EmployeeExtraWorkDayTable
import com.bookk.business.data.orm.table.EmployeeTable
import com.bookk.business.data.orm.table.EmployeeWorkingHoursTable
import com.bookk.business.data.orm.table.ServiceGroupTable
import com.bookk.business.data.orm.table.ServiceTable
import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.api.employee.entity.ScheduleFollowing
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.permissions.ResourcePermission
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class EmployeeDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            BusinessTable,
            BusinessDashboardTable,
            BusinessPermissionGrantsTable,
            BusinessWorkingHoursTable,
            BusinessDayOffTable,
            BusinessExtraWorkDayTable,
            ServiceGroupTable,
            ServiceTable,
            EmployeeTable,
            EmployeeCanProvideServiceTable,
            EmployeeWorkingHoursTable,
            EmployeeDayOffTable,
            EmployeeExtraWorkDayTable,
        )
        val contactCipher = testContactCipher()
        val sut = EmployeeDataSourceImpl(contactCipher)
        val businessSut = BusinessDataSourceImpl()
        val serviceSut = ServiceDataSourceImpl()
        val permissionSut = BusinessPermissionDataSourceImpl()
        lateinit var businessId: Uuid

        suspend fun setup() {
            businessId = suspendTransaction {
                businessSut.createBusiness(Uuid.random(), "Test Business", "USD", TimeZone.UTC)
            }.id
        }

        suspend fun createService(name: String = "stub-service"): Service {
            val group = suspendTransaction {
                serviceSut.createServiceGroup(ServiceGroup.stub(businessId = businessId, name = "group-$name"))
            }
            return suspendTransaction {
                serviceSut.createService(Service.stub(businessId = businessId, group = group, name = name))
            }
        }

        suspend fun rowsOf(employeeId: Uuid): Long {
            return suspendTransaction {
                val services = EmployeeCanProvideServiceTable.selectAll()
                    .where { EmployeeCanProvideServiceTable.employeeId eq employeeId }
                    .count()
                val workingHours = EmployeeWorkingHoursTable.selectAll()
                    .where { EmployeeWorkingHoursTable.employeeId eq employeeId }
                    .count()
                val daysOff = EmployeeDayOffTable.selectAll()
                    .where { EmployeeDayOffTable.employeeId eq employeeId }
                    .count()
                val extraWorkDays = EmployeeExtraWorkDayTable.selectAll()
                    .where { EmployeeExtraWorkDayTable.employeeId eq employeeId }
                    .count()
                val grants = BusinessPermissionGrantsTable.selectAll()
                    .where { BusinessPermissionGrantsTable.employeeId eq employeeId }
                    .count()
                services + workingHours + daysOff + extraWorkDays + grants
            }
        }
    }

    @Test
    fun `should count only the active employees of one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
            val suspended = fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
            fixture.sut.setSuspendedAt(suspended.id, Instant.parse("2000-01-01T00:00:00Z"))
            fixture.sut.createEmployee(Employee.stub(businessId = otherBusinessId))
        }

        whenn()
        val count = suspendTransaction { fixture.sut.countActiveEmployees(fixture.businessId) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should list only the active employees of one business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        val active = suspendTransaction {
            val active = fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
            val suspended = fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
            fixture.sut.setSuspendedAt(suspended.id, Instant.parse("2000-01-01T00:00:00Z"))
            fixture.sut.createEmployee(Employee.stub(businessId = otherBusinessId))
            active
        }

        whenn()
        val employees = suspendTransaction { fixture.sut.getActiveEmployees(fixture.businessId) }

        then()
        assertEquals(listOf(active.id), employees.map { it.id })
    }

    @Test
    fun `should list active employees with their services, schedule and permissions`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val service = fixture.createService()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))),
        )
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    services = listOf(service),
                    schedule = schedule,
                    permissions = BusinessPermissions.VIEW_ONLY,
                ),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        whenn()
        val employees = suspendTransaction { fixture.sut.getActiveEmployees(fixture.businessId) }

        then()
        assertEquals(listOf(found), employees)
        assertEquals(listOf(service.id), employees.single().services.map { it.id })
        assertEquals(BusinessPermissions.VIEW_ONLY, employees.single().permissions)
    }

    @Test
    fun `should create employee and retrieve by business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = Employee.stub(
            businessId = fixture.businessId,
            name = "Alice",
            lastName = "Smith",
            phone = "+1234567890",
            email = "alice@test.com",
        )

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }
        val employees = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(1, employees.size)
        assertEquals("Alice", employees.first().name)
        assertEquals("Smith", employees.first().lastName)
        assertEquals("+1234567890", employees.first().phone)
        assertEquals("alice@test.com", employees.first().email)
        assertEquals(fixture.businessId, created.businessId)
    }

    @Test
    fun `should create employee without phone and email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = Employee.stub(
            businessId = fixture.businessId,
            name = "Bob",
            lastName = "Jones",
            phone = null,
            email = null,
        )

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertNotNull(found)
        assertNull(found!!.phone)
        assertNull(found.email)
    }

    @Test
    fun `should create employee linked to user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val employee = Employee.stub(businessId = fixture.businessId, userId = userId)

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }

        then()
        assertEquals(userId, created.userId)
    }

    @Test
    fun `should return empty list when no employees exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertTrue(employees.isEmpty())
    }

    @Test
    fun `should return null when employee belongs to another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployee(Uuid.random(), created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should return null for a removed employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        suspendTransaction { fixture.sut.deleteEmployee(fixture.businessId, created.id) }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertNull(found)
    }

    @Test
    fun `should delete employee and return true`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }

        whenn()
        val deleted = suspendTransaction { fixture.sut.deleteEmployee(fixture.businessId, created.id) }
        val remaining = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertTrue(deleted)
        assertTrue(remaining.isEmpty())
    }

    @Test
    fun `should return false when deleting non-existent employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val deleted = suspendTransaction { fixture.sut.deleteEmployee(fixture.businessId, Uuid.random()) }

        then()
        assertFalse(deleted)
    }

    @Test
    fun `should update employees linked to user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    name = "Old",
                    lastName = "Name",
                    phone = "+1111111111",
                    email = "old@test.com",
                    userId = userId,
                ),
            )
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateIntegratedEmployees(
                userId,
                "New",
                "Surname",
                "new@test.com",
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(1, updated)
        assertNotNull(found)
        assertEquals("New", found!!.name)
        assertEquals("Surname", found.lastName)
        assertEquals("+1111111111", found.phone)
        assertEquals("new@test.com", found.email)
        assertEquals(userId, found.userId)
    }

    @Test
    fun `should not update employees belonging to another user when syncing profile`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    name = "Keep",
                    lastName = "Me",
                    userId = Uuid.random(),
                ),
            )
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateIntegratedEmployees(
                Uuid.random(),
                "New",
                "Surname",
                "new@test.com",
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(0, updated)
        assertEquals("Keep", found!!.name)
    }

    @Test
    fun `should return no services when employee has no assignments`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertTrue(found!!.services.isEmpty())
    }

    @Test
    fun `should expose assigned services on employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService(name = "haircut")
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, employee.id) }

        then()
        assertEquals(1, found!!.services.size)
        assertEquals(service.id, found.services.first().id)
        assertEquals("haircut", found.services.first().name)
    }

    @Test
    fun `should expose assigned services when listing employees of business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val first = fixture.createService(name = "haircut")
        val second = fixture.createService(name = "shave")
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(first, second))) }

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(1, employees.size)
        assertEquals(
            setOf(first.id, second.id),
            employees
                .first()
                .services
                .map { it.id }
                .toSet(),
        )
    }

    @Test
    fun `should persist services provided on employee creation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val service = fixture.createService(name = "massage")

        whenn()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, services = listOf(service)),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(service.id), created.services.map { it.id })
        assertEquals(listOf(service.id), found!!.services.map { it.id })
    }

    @Test
    fun `should list service ids assigned through update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()

        whenn()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }
        val serviceIds = suspendTransaction { fixture.sut.getServiceIds(employee.id) }

        then()
        assertEquals(listOf(service.id), serviceIds)
    }

    @Test
    fun `should not duplicate service row when employee is updated with the same services twice`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()

        whenn()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }
        val serviceIds = suspendTransaction { fixture.sut.getServiceIds(employee.id) }

        then()
        assertEquals(1, serviceIds.size)
    }

    @Test
    fun `should return employees that can provide a service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val provider = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, name = "Provider"))
        }
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, name = "Other"))
        }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(provider).copy(services = listOf(service))) }

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployeesByService(service.id) }

        then()
        assertEquals(1, employees.size)
        assertEquals("Provider", employees.first().name)
    }

    @Test
    fun `should cascade delete assignments when employee is deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }

        whenn()
        suspendTransaction { fixture.sut.deleteEmployee(fixture.businessId, employee.id) }
        val employees = suspendTransaction { fixture.sut.getEmployeesByService(service.id) }

        then()
        assertTrue(employees.isEmpty())
    }

    @Test
    fun `should cascade delete assignments when service is deleted`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }

        whenn()
        suspendTransaction { fixture.serviceSut.deleteService(service.id, fixture.businessId) }
        val serviceIds = suspendTransaction { fixture.sut.getServiceIds(employee.id) }

        then()
        assertTrue(serviceIds.isEmpty())
    }

    @Test
    fun `should give only the requested ids of employees of the business, suspended ones included`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        val active = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val suspended = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        suspendTransaction { fixture.sut.setSuspendedAt(suspended.id, Instant.parse("2000-01-01T00:00:00Z")) }
        val notRequested = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val foreign = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = otherBusinessId)) }
        val requested = setOf(active.id, suspended.id, foreign.id, Uuid.random())

        whenn()
        val existing = suspendTransaction { fixture.sut.getExistingEmployeeIds(fixture.businessId, requested) }

        then()
        assertEquals(setOf(active.id, suspended.id), existing)
        assertFalse(notRequested.id in existing)
    }

    @Test
    fun `should give the ids of the employees who provide a service of the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val provider = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(provider).copy(services = listOf(service))) }

        whenn()
        val ids = suspendTransaction { fixture.sut.getServiceEmployeeIds(fixture.businessId, service.id) }
        val idsInOtherBusiness = suspendTransaction { fixture.sut.getServiceEmployeeIds(Uuid.random(), service.id) }

        then()
        assertEquals(setOf(provider.id), ids)
        assertTrue(idsInOtherBusiness.isEmpty())
    }

    @Test
    fun `should assign a service to employees and keep the services they already provide`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val first = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val second = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val provided = fixture.createService(name = "haircut")
        val service = fixture.createService(name = "shave")
        suspendTransaction { fixture.sut.updateEmployee(updateModel(first).copy(services = listOf(provided))) }

        whenn()
        suspendTransaction { fixture.sut.assignService(fixture.businessId, service.id, setOf(first.id, second.id)) }

        then()
        assertEquals(setOf(provided.id, service.id), suspendTransaction { fixture.sut.getServiceIds(first.id) }.toSet())
        assertEquals(listOf(service.id), suspendTransaction { fixture.sut.getServiceIds(second.id) })
    }

    @Test
    fun `should leave one row when assigning a service the employee already provides`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }

        whenn()
        suspendTransaction { fixture.sut.assignService(fixture.businessId, service.id, setOf(employee.id)) }

        then()
        assertEquals(listOf(service.id), suspendTransaction { fixture.sut.getServiceIds(employee.id) })
    }

    @Test
    fun `should unassign a service from the given employees only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val removed = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val kept = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val other = fixture.createService(name = "haircut")
        val service = fixture.createService(name = "shave")
        suspendTransaction {
            fixture.sut.updateEmployee(updateModel(removed).copy(services = listOf(other, service)))
            fixture.sut.updateEmployee(updateModel(kept).copy(services = listOf(service)))
        }

        whenn()
        suspendTransaction { fixture.sut.unassignService(fixture.businessId, service.id, setOf(removed.id)) }

        then()
        assertEquals(listOf(other.id), suspendTransaction { fixture.sut.getServiceIds(removed.id) })
        assertEquals(listOf(service.id), suspendTransaction { fixture.sut.getServiceIds(kept.id) })
    }

    @Test
    fun `should not unassign a service of another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val service = fixture.createService()
        suspendTransaction { fixture.sut.updateEmployee(updateModel(employee).copy(services = listOf(service))) }

        whenn()
        suspendTransaction { fixture.sut.unassignService(Uuid.random(), service.id, setOf(employee.id)) }

        then()
        assertEquals(listOf(service.id), suspendTransaction { fixture.sut.getServiceIds(employee.id) })
    }

    @Test
    fun `should return employee by user id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployeeByUserId(fixture.businessId, userId) }

        then()
        assertNotNull(found)
        assertEquals(created.id, found?.id)
        assertEquals(userId, found?.userId)
    }

    @Test
    fun `should reject a second employee row for the same user in the same business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
            }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.UniqueConstraintFailed)
    }

    @Test
    fun `should allow the same user to be an employee of different businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.createEmployee(Employee.stub(businessId = otherBusinessId, userId = userId))
            }
        }

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return null when user is not an employee of the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }

        whenn()
        val otherUser = suspendTransaction { fixture.sut.getEmployeeByUserId(fixture.businessId, Uuid.random()) }
        val otherBusiness = suspendTransaction { fixture.sut.getEmployeeByUserId(Uuid.random(), userId) }

        then()
        assertNull(otherUser)
        assertNull(otherBusiness)
    }

    @Test
    fun `should have no working days and no day offs by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertTrue(created.schedule.activeDays().isEmpty())
        assertTrue(created.schedule.dayOffs.isEmpty())
        assertTrue(found!!.schedule.activeDays().isEmpty())
        assertTrue(found.schedule.dayOffs.isEmpty())
    }

    @Test
    fun `should persist explicitly assigned working days and hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(13, 0)))),
        )
        val employee = Employee.stub(businessId = fixture.businessId, schedule = schedule)

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), created.schedule.activeDays())
        assertEquals(
            listOf(WorkHour(LocalTime(9, 0), LocalTime(13, 0))),
            created.schedule.workingHours()[DayOfWeek.MONDAY],
        )
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), found!!.schedule.activeDays())
        assertEquals(
            listOf(WorkHour(LocalTime(9, 0), LocalTime(13, 0))),
            found.schedule.workingHours()[DayOfWeek.MONDAY],
        )
    }

    @Test
    fun `should persist explicitly assigned extra working days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val extraWorkDay = ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE))
        val schedule =
            Schedule(workingDays = emptyList(), workingHours = emptyMap(), extraWorkDays = listOf(extraWorkDay))
        val employee = Employee.stub(businessId = fixture.businessId, schedule = schedule)

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(extraWorkDay), created.schedule.extraWorkDays)
        assertEquals(listOf(extraWorkDay), found!!.schedule.extraWorkDays)
    }

    @Test
    fun `should replace the extra working days of an employee with an update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val old = ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE))
        val new = ExtraWorkDay(LocalDate(2099, 12, 28), listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0))))
        val employee = Employee.stub(
            businessId = fixture.businessId,
            schedule = Schedule().copy(extraWorkDays = listOf(old)),
        )
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }

        whenn()
        suspendTransaction {
            fixture.sut.updateEmployee(
                updateModel(created).copy(schedule = created.schedule.copy(extraWorkDays = listOf(new))),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(new), found!!.schedule.extraWorkDays)
    }

    @Test
    fun `should delete the day offs and extra working days of employees in the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val future = DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31))
        val futureExtraWorkDay = ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE))
        val schedule = Schedule(
            workingDays = emptyList(),
            workingHours = emptyMap(),
            dayOffs = listOf(DayOffRange(LocalDate(2020, 1, 1), LocalDate(2020, 1, 2)), future),
            extraWorkDays = listOf(
                ExtraWorkDay(LocalDate(2020, 1, 5), listOf(WorkHour.NINE_TO_FIVE)),
                futureExtraWorkDay,
            ),
        )
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, schedule = schedule))
        }

        whenn()
        suspendTransaction { fixture.sut.deletePastScheduleDays() }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(future), found!!.schedule.dayOffs)
        assertEquals(listOf(futureExtraWorkDay), found.schedule.extraWorkDays)
    }

    @Test
    fun `should persist explicitly assigned day offs`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val dayOff = DayOffRange(LocalDate(2026, 1, 1), LocalDate(2026, 1, 2))
        val schedule = Schedule(workingDays = emptyList(), workingHours = emptyMap(), dayOffs = listOf(dayOff))
        val employee = Employee.stub(businessId = fixture.businessId, schedule = schedule)

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(employee) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(dayOff), created.schedule.dayOffs)
        assertEquals(listOf(dayOff), found!!.schedule.dayOffs)
    }

    @Test
    fun `should update employee name lastname phone and email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    name = "Old",
                    lastName = "Name",
                    phone = "+1000",
                    email = "old@test.com",
                ),
            )
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateEmployee(
                updateModel(created).copy(name = "New", lastName = "Surname", phone = "+2000", email = "new@test.com"),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals("New", updated.name)
        assertEquals("Surname", updated.lastName)
        assertEquals("+2000", updated.phone)
        assertEquals("new@test.com", updated.email)
        assertEquals("New", found!!.name)
        assertEquals("Surname", found.lastName)
        assertEquals("+2000", found.phone)
        assertEquals("new@test.com", found.email)
    }

    @Test
    fun `should set the employee label on update and return it on every read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateEmployee(updateModel(created).copy(label = "Senior stylist"))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }
        val byUser = suspendTransaction { fixture.sut.getEmployeeByUserId(fixture.businessId, created.userId) }
        val listed = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }
        val active = suspendTransaction { fixture.sut.getActiveEmployees(fixture.businessId) }

        then()
        assertEquals("Senior stylist", updated.label)
        assertEquals("Senior stylist", found!!.label)
        assertEquals("Senior stylist", byUser!!.label)
        assertEquals(listOf("Senior stylist"), listed.map { it.label })
        assertEquals(listOf("Senior stylist"), active.map { it.label })
    }

    @Test
    fun `should clear the employee label on update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        suspendTransaction { fixture.sut.updateEmployee(updateModel(created).copy(label = "Manager")) }

        whenn()
        val updated = suspendTransaction { fixture.sut.updateEmployee(updateModel(created).copy(label = null)) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertNull(updated.label)
        assertNull(found!!.label)
    }

    @Test
    fun `should keep the employee label when the user's profile is synced`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        suspendTransaction { fixture.sut.updateEmployee(updateModel(created).copy(label = "Manager")) }

        whenn()
        suspendTransaction {
            fixture.sut.updateIntegratedEmployees(
                created.userId,
                "New",
                "Surname",
                "new@test.com",
                null,
                Instant.fromEpochMilliseconds(1000),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals("New", found!!.name)
        assertEquals("Manager", found.label)
    }

    @Test
    fun `should replace employee schedule on update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.WEDNESDAY),
            workingHours = mapOf(DayOfWeek.WEDNESDAY to listOf(WorkHour(LocalTime(8, 0), LocalTime(12, 0)))),
            dayOffs = listOf(DayOffRange(LocalDate(2026, 2, 1), LocalDate(2026, 2, 2))),
        )

        whenn()
        val updated = suspendTransaction { fixture.sut.updateEmployee(updateModel(created).copy(schedule = schedule)) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(listOf(DayOfWeek.WEDNESDAY), updated.schedule.activeDays())
        assertEquals(schedule.dayOffs, updated.schedule.dayOffs)
        assertEquals(listOf(DayOfWeek.WEDNESDAY), found!!.schedule.activeDays())
        assertEquals(schedule.dayOffs, found.schedule.dayOffs)
    }

    @Test
    fun `should replace employee services on update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val kept = fixture.createService(name = "kept")
        val dropped = fixture.createService(name = "dropped")
        val added = fixture.createService(name = "added")
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, services = listOf(kept, dropped)))
        }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateEmployee(updateModel(created).copy(services = listOf(kept, added)))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(setOf(kept.id, added.id), updated.services.map { it.id }.toSet())
        assertEquals(setOf(kept.id, added.id), found!!.services.map { it.id }.toSet())
    }

    @Test
    fun `should throw not found when updating employee that does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result = runCatching {
            suspendTransaction {
                fixture.sut.updateEmployee(
                    updateModel(Employee.stub(id = Uuid.random(), businessId = fixture.businessId)),
                )
            }
        }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    @Test
    fun `should delete the deleted user's employee rows with their services, schedule and grants`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val service = fixture.createService()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.WEDNESDAY),
            workingHours = mapOf(DayOfWeek.WEDNESDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))),
            dayOffs = listOf(DayOffRange(LocalDate(2099, 1, 1), LocalDate(2099, 1, 2))),
        )
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    userId = userId,
                    services = listOf(service),
                    schedule = schedule,
                    permissions = BusinessPermissions.FULL,
                ),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.deleteEmployeesByUserId(userId) }

        then()
        assertNull(suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) })
        assertEquals(0L, fixture.rowsOf(created.id))
    }

    @Test
    fun `should keep the employees of other users when deleting a user's employee rows`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val other = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }

        whenn()
        suspendTransaction { fixture.sut.deleteEmployeesByUserId(Uuid.random()) }

        then()
        assertNotNull(suspendTransaction { fixture.sut.getEmployee(fixture.businessId, other.id) })
    }

    @Test
    fun `should give the businesses where the user is an employee only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }
        suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }

        whenn()
        val found = suspendTransaction { fixture.sut.getBusinessIdsOfUserForUpdate(userId) }

        then()
        assertEquals(listOf(fixture.businessId), found)
    }

    @Test
    fun `should give every employee row of the user with its leaving date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val leavesAt = Instant.parse("2030-01-08T10:00:00Z")
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        val first = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = userId))
        }
        val second = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = otherBusinessId, userId = userId))
        }
        suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        suspendTransaction { fixture.sut.setLeavesAt(listOf(second.id), leavesAt) }

        whenn()
        val found = suspendTransaction { fixture.sut.getEmployeesOfUserForUpdate(userId) }

        then()
        assertEquals(mapOf(first.id to null, second.id to leavesAt), found.associate { it.id to it.leavesAt })
        assertEquals(setOf(first.name), found.map { it.name }.toSet())
    }

    @Test
    fun `should set the leaving date of the given employees only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val leavesAt = Instant.parse("2030-01-08T10:00:00Z")
        val leaving = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val staying = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }

        whenn()
        suspendTransaction { fixture.sut.setLeavesAt(listOf(leaving.id), leavesAt) }

        then()
        assertEquals(leavesAt, suspendTransaction { fixture.sut.getEmployee(fixture.businessId, leaving.id) }?.leavesAt)
        assertNull(suspendTransaction { fixture.sut.getEmployee(fixture.businessId, staying.id) }?.leavesAt)
    }

    @Test
    fun `should clear the leaving date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employee = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId))
        }
        suspendTransaction { fixture.sut.setLeavesAt(listOf(employee.id), Instant.parse("2030-01-08T10:00:00Z")) }

        whenn()
        suspendTransaction { fixture.sut.setLeavesAt(listOf(employee.id), null) }

        then()
        assertNull(suspendTransaction { fixture.sut.getEmployee(fixture.businessId, employee.id) }?.leavesAt)
    }

    @Test
    fun `should persist employee permissions on creation`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val permissions = BusinessPermissions.stub(
            clients = ResourcePermission(view = true, update = true, delete = false),
        )

        whenn()
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, permissions = permissions))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(permissions, created.permissions)
        assertEquals(permissions, found!!.permissions)
    }

    @Test
    fun `should return each employee with own permissions when listing employees of business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val owner = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, permissions = BusinessPermissions.FULL),
            )
        }
        val viewer = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    permissions = BusinessPermissions.stub(
                        services = ResourcePermission(view = true, update = false, delete = false),
                    ),
                ),
            )
        }

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(2, employees.size)
        assertEquals(BusinessPermissions.FULL, employees.single { it.id == owner.id }.permissions)
        assertEquals(viewer.permissions, employees.single { it.id == viewer.id }.permissions)
    }

    @Test
    fun `should return employee with no permissions when user has no grants`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, permissions = BusinessPermissions.FULL),
            )
        }
        suspendTransaction {
            BusinessPermissionGrantsTable.deleteWhere {
                BusinessPermissionGrantsTable.employeeId eq
                    created.id
            }
        }

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(1, employees.size)
        assertEquals(BusinessPermissions.NONE, employees.single().permissions)
    }

    @Test
    fun `should not mix in grants the same user holds in another business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val userId = Uuid.random()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other Business", "USD", TimeZone.UTC)
        }.id
        suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = otherBusinessId, userId = userId, permissions = BusinessPermissions.FULL),
            )
        }
        val permissions = BusinessPermissions.stub(
            appointments = ResourcePermission(view = true, update = false, delete = false),
        )
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, userId = userId, permissions = permissions),
            )
        }

        whenn()
        val byId = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }
        val byUserId = suspendTransaction { fixture.sut.getEmployeeByUserId(fixture.businessId, userId) }
        val listed = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(permissions, byId!!.permissions)
        assertEquals(permissions, byUserId!!.permissions)
        assertEquals(listOf(permissions), listed.map { it.permissions })
    }

    @Test
    fun `should reflect a permission change on the next employee read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, permissions = BusinessPermissions.NONE),
            )
        }
        val granted = ResourcePermission(view = true, update = true, delete = false)

        whenn()
        suspendTransaction {
            fixture.permissionSut.setPermissions(created, mapOf(BusinessResource.CLIENTS to granted))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(BusinessPermissions.stub(clients = granted), found!!.permissions)
    }

    @Test
    fun `should keep permissions when employee is updated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val permissions = BusinessPermissions.stub(
            employees = ResourcePermission(view = true, update = false, delete = false),
        )
        val created = suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, permissions = permissions))
        }

        whenn()
        val updated = suspendTransaction { fixture.sut.updateEmployee(updateModel(created).copy(name = "Renamed")) }

        then()
        assertEquals("Renamed", updated.name)
        assertEquals(permissions, updated.permissions)
    }

    @Test
    fun `should include permissions when listing employees that can provide a service`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val service = fixture.createService()
        val permissions = BusinessPermissions.stub(
            services = ResourcePermission(view = true, update = false, delete = false),
        )
        suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, services = listOf(service), permissions = permissions),
            )
        }

        whenn()
        val employees = suspendTransaction { fixture.sut.getEmployeesByService(service.id) }

        then()
        assertEquals(listOf(permissions), employees.map { it.permissions })
    }

    @Test
    fun `should be active by default`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }

        then()
        assertNull(created.suspendedAt)
    }

    @Test
    fun `should persist the suspension time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val suspendedAt = Instant.fromEpochMilliseconds(1_700_000_000_000)

        whenn()
        val updated = suspendTransaction { fixture.sut.setSuspendedAt(created.id, suspendedAt) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(suspendedAt, updated.suspendedAt)
        assertEquals(suspendedAt, found?.suspendedAt)
    }

    @Test
    fun `should clear the suspension time on reinstatement`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        suspendTransaction { fixture.sut.setSuspendedAt(created.id, Instant.fromEpochMilliseconds(1_700_000_000_000)) }

        whenn()
        suspendTransaction { fixture.sut.setSuspendedAt(created.id, null) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertNull(found?.suspendedAt)
    }

    @Test
    fun `should keep stored permissions while suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, permissions = BusinessPermissions.VIEW_ONLY),
            )
        }

        whenn()
        val updated =
            suspendTransaction {
                fixture.sut.setSuspendedAt(created.id, Instant.fromEpochMilliseconds(1_700_000_000_000))
            }

        then()
        assertEquals(BusinessPermissions.VIEW_ONLY, updated.permissions)
    }

    @Test
    fun `should throw not found when suspending employee that does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val result =
            runCatching {
                suspendTransaction { fixture.sut.setSuspendedAt(Uuid.random(), Instant.fromEpochMilliseconds(1)) }
            }

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
    }

    private fun updateModel(employee: Employee) = EmployeeUpdateModel(
        id = employee.id,
        businessId = employee.businessId,
        name = employee.name,
        lastName = employee.lastName,
        phone = employee.phone,
        email = employee.email,
        services = employee.services,
        schedule = employee.schedule,
        label = employee.label,
        scheduleFollowing = employee.scheduleFollowing,
    )

    @Test
    fun `should list the user ids of the other members of the business the user owns`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val memberId = Uuid.random()
        val otherOwnerId = Uuid.random()
        val owned = suspendTransaction { fixture.businessSut.createBusiness(ownerId, "Owned", "USD", TimeZone.UTC) }
        val other =
            suspendTransaction { fixture.businessSut.createBusiness(otherOwnerId, "Other", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = owned.id, userId = ownerId))
            fixture.sut.createEmployee(Employee.stub(businessId = owned.id, userId = memberId))
            fixture.sut.createEmployee(Employee.stub(businessId = other.id, userId = Uuid.random()))
        }

        whenn()
        val members = suspendTransaction { fixture.sut.getOwnedBusinessMemberUserIds(ownerId) }

        then()
        assertEquals(listOf(memberId), members)
    }

    @Test
    fun `should list a member of several businesses the user owns once`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val memberId = Uuid.random()
        suspendTransaction {
            val first = fixture.businessSut.createBusiness(ownerId, "First", "USD", TimeZone.UTC)
            val second = fixture.businessSut.createBusiness(ownerId, "Second", "USD", TimeZone.UTC)
            fixture.sut.createEmployee(Employee.stub(businessId = first.id, userId = memberId))
            fixture.sut.createEmployee(Employee.stub(businessId = second.id, userId = memberId))
        }

        whenn()
        val members = suspendTransaction { fixture.sut.getOwnedBusinessMemberUserIds(ownerId) }

        then()
        assertEquals(listOf(memberId), members)
    }

    @Test
    fun `should list no members for a user who owns no business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val employeeUserId = Uuid.random()
        suspendTransaction {
            fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId, userId = employeeUserId))
        }

        whenn()
        val members = suspendTransaction { fixture.sut.getOwnedBusinessMemberUserIds(employeeUserId) }

        then()
        assertTrue(members.isEmpty())
    }

    @Test
    fun `should store whether an employee follows the business schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val follower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
            )
        }
        val other = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val listed = suspendTransaction { fixture.sut.getEmployees(fixture.businessId) }

        then()
        assertEquals(ScheduleFollowing.WORKING_WEEK, follower.scheduleFollowing)
        assertEquals(ScheduleFollowing.OWN, other.scheduleFollowing)
        assertEquals(
            mapOf(follower.id to ScheduleFollowing.WORKING_WEEK, other.id to ScheduleFollowing.OWN),
            listed.associate { it.id to it.scheduleFollowing },
        )
    }

    @Test
    fun `should change whether an employee follows the business schedule on update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateEmployee(updateModel(created).copy(scheduleFollowing = ScheduleFollowing.WORKING_WEEK))
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(ScheduleFollowing.WORKING_WEEK, updated.scheduleFollowing)
        assertEquals(ScheduleFollowing.WORKING_WEEK, found!!.scheduleFollowing)
    }

    @Test
    fun `should keep whether an employee follows the business schedule when the update carries no flag`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val created = suspendTransaction {
                fixture.sut.createEmployee(
                    Employee.stub(businessId = fixture.businessId, scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
                )
            }

            whenn()
            val updated = suspendTransaction {
                fixture.sut.updateEmployee(updateModel(created).copy(scheduleFollowing = null))
            }

            then()
            assertEquals(ScheduleFollowing.WORKING_WEEK, updated.scheduleFollowing)
        }

    @Test
    fun `should replace the schedule of the employees who follow the business schedule only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val otherBusinessId = suspendTransaction {
            fixture.businessSut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC)
        }.id
        val follower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
            )
        }
        val own = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val otherFollower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = otherBusinessId, scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.replaceScheduleOfFollowers(fixture.businessId, sundayWeek()) }
        val employees = suspendTransaction {
            listOf(
                fixture.sut.getEmployee(fixture.businessId, follower.id)!!,
                fixture.sut.getEmployee(fixture.businessId, own.id)!!,
                fixture.sut.getEmployee(otherBusinessId, otherFollower.id)!!,
            )
        }

        then()
        val (replaced, kept, otherKept) = employees
        assertTrue(replaced.schedule.sameAs(sundayWeek()))
        assertTrue(kept.schedule.sameAs(own.schedule))
        assertTrue(otherKept.schedule.sameAs(otherFollower.schedule))
    }

    @Test
    fun `should keep the own days of an employee who follows the working week only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val ownDays = Schedule.empty().copy(dayOffs = vacation(), extraWorkDays = listOf(ownExtraWorkDay()))
        val follower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    schedule = ownDays,
                    scheduleFollowing = ScheduleFollowing.WORKING_WEEK,
                ),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.replaceScheduleOfFollowers(fixture.businessId, fullBusinessSchedule()) }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, follower.id) }

        then()
        val expected = sundayWeek().copy(dayOffs = ownDays.dayOffs, extraWorkDays = ownDays.extraWorkDays)
        assertTrue(found!!.schedule.sameAs(expected))
    }

    @Test
    fun `should give an employee who follows the full schedule the business days off and extra working days`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.setup()
            val follower = suspendTransaction {
                fixture.sut.createEmployee(
                    Employee.stub(
                        businessId = fixture.businessId,
                        schedule = Schedule.empty().copy(
                            dayOffs = vacation(),
                            extraWorkDays = listOf(ownExtraWorkDay()),
                        ),
                        scheduleFollowing = ScheduleFollowing.FULL,
                    ),
                )
            }

            whenn()
            suspendTransaction { fixture.sut.replaceScheduleOfFollowers(fixture.businessId, fullBusinessSchedule()) }
            val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, follower.id) }

            then()
            assertTrue(found!!.schedule.sameAs(fullBusinessSchedule()))
        }

    @Test
    fun `should read the replaced days of a full follower again in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val follower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(
                    businessId = fixture.businessId,
                    schedule = Schedule.empty().copy(dayOffs = vacation()),
                    scheduleFollowing = ScheduleFollowing.FULL,
                ),
            )
        }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getEmployees(fixture.businessId)
            fixture.sut.replaceScheduleOfFollowers(fixture.businessId, fullBusinessSchedule())
            fixture.sut.getEmployee(fixture.businessId, follower.id)
        }

        then()
        assertTrue(found!!.schedule.sameAs(fullBusinessSchedule()))
    }

    @Test
    fun `should store an employee who follows the full business schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()

        whenn()
        val created = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, scheduleFollowing = ScheduleFollowing.FULL),
            )
        }
        val found = suspendTransaction { fixture.sut.getEmployee(fixture.businessId, created.id) }

        then()
        assertEquals(ScheduleFollowing.FULL, found!!.scheduleFollowing)
    }

    @Test
    fun `should read the replaced working week again in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val follower = suspendTransaction {
            fixture.sut.createEmployee(
                Employee.stub(businessId = fixture.businessId, scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
            )
        }

        whenn()
        val found = suspendTransaction {
            fixture.sut.getEmployees(fixture.businessId)
            fixture.sut.replaceScheduleOfFollowers(fixture.businessId, sundayWeek())
            fixture.sut.getEmployee(fixture.businessId, follower.id)
        }

        then()
        assertTrue(found!!.schedule.sameAs(sundayWeek()))
    }

    @Test
    fun `should return the new schedule from an update that follows a read in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.setup()
        val created = suspendTransaction { fixture.sut.createEmployee(Employee.stub(businessId = fixture.businessId)) }
        val schedule = sundayWeek().copy(dayOffs = listOf(DayOffRange(LocalDate(2027, 1, 1), LocalDate(2027, 1, 7))))

        whenn()
        val updated = suspendTransaction {
            fixture.sut.getEmployee(fixture.businessId, created.id)
            fixture.sut.updateEmployee(updateModel(created).copy(schedule = schedule))
        }

        then()
        assertTrue(updated.schedule.sameAs(schedule))
    }

    private fun vacation(): List<DayOffRange> {
        return listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
    }

    private fun ownExtraWorkDay(): ExtraWorkDay {
        return ExtraWorkDay(LocalDate(2027, 5, 2), listOf(WorkHour(LocalTime(9, 0), LocalTime(12, 0))))
    }

    private fun fullBusinessSchedule(): Schedule {
        return sundayWeek().copy(
            dayOffs = listOf(DayOffRange(LocalDate(2027, 12, 24), LocalDate(2027, 12, 26))),
            extraWorkDays = listOf(
                ExtraWorkDay(LocalDate(2027, 3, 13), listOf(WorkHour(LocalTime(10, 0), LocalTime(16, 0)))),
            ),
        )
    }

    private fun sundayWeek(): Schedule {
        return Schedule(
            workingDays = listOf(DayOfWeek.SUNDAY),
            workingHours = mapOf(DayOfWeek.SUNDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
        )
    }
}
