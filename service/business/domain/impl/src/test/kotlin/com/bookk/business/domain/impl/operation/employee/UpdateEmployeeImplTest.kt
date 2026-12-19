package com.bookk.business.domain.impl.operation.employee

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.api.employee.entity.ScheduleFollowing
import com.bookk.business.domain.api.employee.operation.UpdateEmployee
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import library.permissions.ResourcePermission
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateEmployeeImplTest {

    private val requestUserId = Uuid.random()
    private val today = LocalDate(2027, 3, 10)
    private val yesterday = LocalDate(2027, 3, 9)
    private val shift = listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))

    private fun withExtraWorkDays(vararg days: ExtraWorkDay): Schedule {
        return Schedule().copy(extraWorkDays = days.toList())
    }

    private class SutFixture {
        val employeeDataSource = mockk<EmployeeDataSource>()
        val businessDataSource = mockk<BusinessDataSource>()
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val clock = TestClock(Instant.parse("2027-03-10T12:00:00Z"))
        val sut = UpdateEmployeeImpl(
            employeeDataSource,
            businessDataSource,
            businessPermissionDataSource,
            transactionManager,
            clock,
        )

        init {
            coEvery { businessDataSource.lockBusiness(any(), RowLock.EXCLUSIVE) } returns LockedBusiness.stub("USD")
            coEvery { businessDataSource.getBusinessById(any()) } returns Business.stub(schedule = Schedule())
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.EMPLOYEES) } returns
                ResourcePermission(view = false, update = true, delete = false)
            coEvery { employeeDataSource.getEmployee(any(), any()) } returns Employee.stub()
        }

        fun grantPermission(permission: ResourcePermission) {
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.EMPLOYEES) } returns
                permission
        }
    }

    @Test
    fun `should update employee successfully`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub()
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        assertEquals(employee, result.getOrNull())
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should update employee without phone or email`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(phone = null, email = null)
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should update employee with an empty last name`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(lastName = "")
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should update employee with a one letter last name`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(lastName = "D")
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should return failure when name is a single letter`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(name = "J")

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when name is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(name = "a".repeat(600))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when last name is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(lastName = "a".repeat(600))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when phone is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(phone = "not-a-phone")

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when email is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(email = "not-an-email")

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when active day has no work hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(workingDays = listOf(DayOfWeek.MONDAY), workingHours = emptyMap())
        val employee = Employee.stub(schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ActiveDayWithoutWorkHours)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when a working range starts and ends at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(0, 0), LocalTime(0, 0)))),
        )
        val employee = Employee.stub(schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.EmptyWorkHourRange)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when day off range start date is after end date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 31), LocalDate(2099, 12, 30)))
        val schedule = Schedule(workingDays = emptyList(), workingHours = emptyMap(), dayOffs = dayOffs)
        val employee = Employee.stub(schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.InvalidDayOffRange)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return success when an active day has work hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0)))),
        )
        val employee = Employee.stub(schedule = schedule)
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should return failure when user has no edit permission for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission(view = true, update = false, delete = false))
        val employee = Employee.stub()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
    }

    @Test
    fun `should return failure when user has no permission record for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission.NONE)
        val employee = Employee.stub()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should assert edit permission against the employee business id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val employee = Employee.stub(businessId = businessId)
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.EMPLOYEES)
        }
    }

    @Test
    fun `should return not found when employee does not belong to the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub()
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns null

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
    }

    @Test
    fun `should save the label trimmed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(label = "Senior stylist")
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(label = "  Senior stylist  "))

        then()
        assertEquals(employee, result.getOrNull())
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should clear the label when the request has none`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(label = null)
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should clear the label when it is blank`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(label = null)
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(label = "   "))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should accept a label of 100 characters after trimming`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(label = "a".repeat(100))
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(label = " ${"a".repeat(100)} "))

        then()
        assertTrue(result.isSuccess) { result.toString() }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should return failure when label is longer than 100 characters`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(label = "a".repeat(101))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ValidationError)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should not let an employee change their own label without the permission to manage employees`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val employee = Employee.stub(userId = requestUserId, label = "Manager")
            fixture.grantPermission(ResourcePermission(view = true, update = false, delete = false))

            whenn()
            val result = fixture.sut(requestUserId, updateModel(employee))

            then()
            assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
            coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        }

    @Test
    fun `should lock the business before any other read`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub()
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(employee.businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(
                requestUserId,
                employee.businessId,
                BusinessResource.EMPLOYEES,
            )
            fixture.employeeDataSource.getEmployee(employee.businessId, employee.id)
            fixture.employeeDataSource.updateEmployee(updateModel(employee))
        }
    }

    @Test
    fun `should return not found when the business does not exist`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub()
        coEvery { fixture.businessDataSource.lockBusiness(employee.businessId, RowLock.EXCLUSIVE) } returns null

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessPermissionDataSource.getPermission(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
    }

    @Test
    fun `should give an employee who starts following the business hours and keep their days off`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
        val employee = Employee.stub(schedule = sundaySchedule().copy(dayOffs = vacation))
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
        coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

        whenn()
        val result = fixture.sut(
            requestUserId,
            updateModel(employee).copy(scheduleFollowing = ScheduleFollowing.WORKING_WEEK),
        )

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateEmployee(
                match {
                    it.scheduleFollowing == ScheduleFollowing.WORKING_WEEK &&
                        it.schedule.sameAs(Schedule().copy(dayOffs = vacation))
                },
            )
        }
    }

    @Test
    fun `should keep the hours of an employee who stops following the business hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = sundaySchedule())
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = Schedule(), scheduleFollowing = ScheduleFollowing.WORKING_WEEK)
        coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(scheduleFollowing = ScheduleFollowing.OWN))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateEmployee(
                match { it.scheduleFollowing == ScheduleFollowing.OWN && it.schedule.sameAs(sundaySchedule()) },
            )
        }
    }

    @Test
    fun `should return failure when an employee who follows the business hours sends other hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = sundaySchedule())
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = Schedule(), scheduleFollowing = ScheduleFollowing.WORKING_WEEK)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(scheduleFollowing = null))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ScheduleFollowsBusiness)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
    }

    @Test
    fun `should save other days off of an employee who keeps following the business hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
        val employee = Employee.stub(
            schedule = Schedule().copy(dayOffs = vacation),
            scheduleFollowing = ScheduleFollowing.WORKING_WEEK,
        )
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = Schedule())
        coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(scheduleFollowing = null))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateEmployee(
                match { it.scheduleFollowing == ScheduleFollowing.WORKING_WEEK && it.schedule.dayOffs == vacation },
            )
        }
    }

    @Test
    fun `should give an employee who starts following the full business schedule an exact copy of it`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessSchedule = fullBusinessSchedule()
            coEvery { fixture.businessDataSource.getBusinessById(any()) } returns
                Business.stub(schedule = businessSchedule)
            val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
            val employee = Employee.stub(schedule = sundaySchedule().copy(dayOffs = vacation))
            coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
            coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

            whenn()
            val result = fixture.sut(
                requestUserId,
                updateModel(employee).copy(scheduleFollowing = ScheduleFollowing.FULL),
            )

            then()
            assertTrue(result.isSuccess)
            coVerify(exactly = 1) {
                fixture.employeeDataSource.updateEmployee(
                    match { it.scheduleFollowing == ScheduleFollowing.FULL && it.schedule.sameAs(businessSchedule) },
                )
            }
        }

    @Test
    fun `should save an employee who keeps following the full business schedule and sends it unchanged`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessSchedule = fullBusinessSchedule()
            coEvery { fixture.businessDataSource.getBusinessById(any()) } returns
                Business.stub(schedule = businessSchedule)
            val employee = Employee.stub(schedule = businessSchedule, scheduleFollowing = ScheduleFollowing.FULL)
            coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
            coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

            whenn()
            val result = fixture.sut(requestUserId, updateModel(employee).copy(scheduleFollowing = null))

            then()
            assertTrue(result.isSuccess)
            coVerify(exactly = 1) {
                fixture.employeeDataSource.updateEmployee(
                    match { it.scheduleFollowing == ScheduleFollowing.FULL && it.schedule.sameAs(businessSchedule) },
                )
            }
        }

    @Test
    fun `should return failure when an employee who follows the full business schedule sends own days off`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessSchedule = fullBusinessSchedule()
            coEvery { fixture.businessDataSource.getBusinessById(any()) } returns
                Business.stub(schedule = businessSchedule)
            val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
            val employee = Employee.stub(schedule = businessSchedule, scheduleFollowing = ScheduleFollowing.FULL)
            coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
            val sent = updateModel(employee).copy(schedule = businessSchedule.copy(dayOffs = vacation))

            whenn()
            val result = fixture.sut(requestUserId, sent)

            then()
            assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ScheduleFollowsBusiness)
            coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        }

    @Test
    fun `should return failure when an employee who follows the full business schedule sends own extra days`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessSchedule = fullBusinessSchedule()
            coEvery { fixture.businessDataSource.getBusinessById(any()) } returns
                Business.stub(schedule = businessSchedule)
            val employee = Employee.stub(schedule = businessSchedule, scheduleFollowing = ScheduleFollowing.FULL)
            coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
            val ownExtraDay = ExtraWorkDay(today.plus(DatePeriod(days = 3)), shift)
            val sent = updateModel(employee).copy(
                schedule = businessSchedule.copy(extraWorkDays = businessSchedule.extraWorkDays + ownExtraDay),
            )

            whenn()
            val result = fixture.sut(requestUserId, sent)

            then()
            assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ScheduleFollowsBusiness)
            coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
        }

    @Test
    fun `should keep the sent days off of an employee who switches from the full schedule to the working week`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessSchedule = fullBusinessSchedule()
            coEvery { fixture.businessDataSource.getBusinessById(any()) } returns
                Business.stub(schedule = businessSchedule)
            val vacation = listOf(DayOffRange(LocalDate(2027, 7, 1), LocalDate(2027, 7, 14)))
            val employee = Employee.stub(schedule = businessSchedule, scheduleFollowing = ScheduleFollowing.FULL)
            coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
            coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee
            val sent = updateModel(employee).copy(
                schedule = businessSchedule.copy(dayOffs = vacation),
                scheduleFollowing = ScheduleFollowing.WORKING_WEEK,
            )

            whenn()
            val result = fixture.sut(requestUserId, sent)

            then()
            assertTrue(result.isSuccess)
            val expected = businessSchedule.copy(dayOffs = vacation)
            coVerify(exactly = 1) {
                fixture.employeeDataSource.updateEmployee(
                    match { it.scheduleFollowing == ScheduleFollowing.WORKING_WEEK && it.schedule.sameAs(expected) },
                )
            }
        }

    @Test
    fun `should keep the schedule of an employee who stops following the full business schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = sundaySchedule())
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = fullBusinessSchedule(), scheduleFollowing = ScheduleFollowing.FULL)
        coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee).copy(scheduleFollowing = ScheduleFollowing.OWN))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.businessDataSource.getBusinessById(any()) }
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateEmployee(
                match { it.scheduleFollowing == ScheduleFollowing.OWN && it.schedule.sameAs(sundaySchedule()) },
            )
        }
    }

    @Test
    fun `should not read the business schedule for an employee who does not follow it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = sundaySchedule())
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.businessDataSource.getBusinessById(any()) }
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should return failure when an extra working day has no work hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(today, emptyList())))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ExtraWorkDayWithoutWorkHours)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when an extra working day range starts and ends at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val empty = listOf(WorkHour(LocalTime(10, 0), LocalTime(10, 0)))
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(today, empty)))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.EmptyWorkHourRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when two extra working days fall on one date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = withExtraWorkDays(ExtraWorkDay(today, shift), ExtraWorkDay(today, shift))
        val employee = Employee.stub(schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.DuplicateExtraWorkDay)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when there are more extra working days than allowed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val days = (0..Schedule.MAX_EXTRA_WORK_DAYS).map { ExtraWorkDay(today.plus(DatePeriod(days = it)), shift) }
        val employee = Employee.stub(schedule = withExtraWorkDays(*days.toTypedArray()))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ExtraWorkDaysLimitReached)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should save extra working days from today on`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val days = (0 until Schedule.MAX_EXTRA_WORK_DAYS).map { ExtraWorkDay(today.plus(DatePeriod(days = it)), shift) }
        val employee = Employee.stub(schedule = withExtraWorkDays(*days.toTypedArray()))
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.employeeDataSource.updateEmployee(updateModel(employee)) }
    }

    @Test
    fun `should return failure when a new extra working day is before today`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(yesterday, shift)))
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = withExtraWorkDays())

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ExtraWorkDayInPast)
        coVerify(exactly = 0) { fixture.employeeDataSource.updateEmployee(any()) }
    }

    @Test
    fun `should keep a past extra working day that is already stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(yesterday, shift)))
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns employee
        coEvery { fixture.employeeDataSource.updateEmployee(updateModel(employee)) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should tell a past extra working day by the business time zone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.clock.now = Instant.parse("2027-03-10T23:30:00Z")
        coEvery { fixture.businessDataSource.lockBusiness(any(), RowLock.EXCLUSIVE) } returns
            LockedBusiness.stub(timeZone = TimeZone.of("Europe/Kyiv"))
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(today, shift)))
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = withExtraWorkDays())

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is UpdateEmployee.Error.ExtraWorkDayInPast)
    }

    @Test
    fun `should check the permission before looking for past extra working days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission.NONE)
        val employee = Employee.stub(schedule = withExtraWorkDays(ExtraWorkDay(yesterday, shift)))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should save the own extra working days of an employee who follows the business hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val extraWorkDays = listOf(ExtraWorkDay(today, shift))
        val employee = Employee.stub(
            schedule = Schedule().copy(extraWorkDays = extraWorkDays),
            scheduleFollowing = ScheduleFollowing.WORKING_WEEK,
        )
        coEvery { fixture.employeeDataSource.getEmployee(employee.businessId, employee.id) } returns
            employee.copy(schedule = Schedule())
        coEvery { fixture.employeeDataSource.updateEmployee(any()) } returns employee

        whenn()
        val result = fixture.sut(requestUserId, updateModel(employee))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.updateEmployee(match { it.schedule.extraWorkDays == extraWorkDays })
        }
    }

    private fun sundaySchedule() = Schedule(
        workingDays = listOf(DayOfWeek.SUNDAY),
        workingHours = mapOf(DayOfWeek.SUNDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
    )

    private fun fullBusinessSchedule(): Schedule {
        return Schedule().copy(
            dayOffs = listOf(DayOffRange(LocalDate(2027, 12, 24), LocalDate(2027, 12, 26))),
            extraWorkDays = listOf(ExtraWorkDay(LocalDate(2027, 3, 14), shift)),
        )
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
}
