package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.business.operation.UpdateBusiness
import com.bookk.business.domain.datasource.BusinessDataSource
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.domain.entity.Error
import com.bookk.core.test.TestClock
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.event.BusinessEvent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import io.mockk.slot
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import library.permissions.ResourcePermission
import library.schedule.DayOfWeekSchedule
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateBusinessImplTest {

    private val requestUserId = Uuid.random()

    private class SutFixture {
        val businessDataSource = mockk<BusinessDataSource>(relaxed = true)
        val serviceDataSource = mockk<ServiceDataSource>()
        val employeeDataSource = mockk<EmployeeDataSource>(relaxUnitFun = true)
        val businessPermissionDataSource = mockk<BusinessPermissionDataSource>(relaxed = true)
        val transactionManager = mockk<TransactionManager>()
        val eventProducer = mockk<StandardEventProducer>(relaxed = true)
        val clock = TestClock(Instant.parse("2027-03-10T12:00:00Z"))
        val sut =
            UpdateBusinessImpl(
                businessDataSource,
                serviceDataSource,
                employeeDataSource,
                businessPermissionDataSource,
                transactionManager,
                eventProducer,
                clock,
            )

        init {
            coEvery { businessDataSource.lockBusiness(any(), RowLock.EXCLUSIVE) } returns LockedBusiness.stub("USD")
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.BUSINESS) } returns
                ResourcePermission.FULL
        }

        fun grantPermission(permission: ResourcePermission) {
            coEvery { businessPermissionDataSource.getPermission(any(), any(), BusinessResource.BUSINESS) } returns
                permission
        }

        fun givenStoredSchedule(businessId: Uuid, schedule: Schedule) {
            coEvery { businessDataSource.getBusinessById(businessId) } returns
                Business.stub(id = businessId, schedule = schedule)
        }
    }

    private val today = LocalDate(2027, 3, 10)
    private val yesterday = LocalDate(2027, 3, 9)
    private val sundayShift = listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))

    private fun withExtraWorkDays(vararg days: ExtraWorkDay): Schedule {
        return scheduleOf(DayOfWeek.MONDAY).copy(extraWorkDays = days.toList())
    }

    private fun updateModel(
        id: Uuid = Uuid.random(),
        name: String? = null,
        description: String? = null,
        address: String? = null,
        location: Business.Location? = null,
        currencyCode: String? = null,
        timeZone: TimeZone? = null,
        socials: List<Business.Social>? = null,
        schedule: Schedule? = null,
        dayOffs: List<DayOffRange> = emptyList(),
        clientDataRetentionMonths: Int? = null,
    ) = BusinessUpdateModel(
        id = id,
        name = name,
        description = description,
        address = address,
        location = location,
        currencyCode = currencyCode,
        timeZone = timeZone,
        socials = socials,
        schedule = schedule?.copy(dayOffs = dayOffs),
        clientDataRetentionMonths = clientDataRetentionMonths,
    )

    private fun scheduleOf(vararg days: DayOfWeek) = Schedule(
        workingDays = days.toList(),
        workingHours = days.associateWith { listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0))) },
    )

    @Test
    fun `should return success when truncated values are provided`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val updateModel = updateModel(
            id = businessId,
            name = "A".repeat(1000),
            description = "D".repeat(2000),
            address = "Addr".repeat(200),
            timeZone = TimeZone.UTC,
            socials = listOf(Business.Social(Business.SocialKind.INSTAGRAM, "V".repeat(500))),
        )

        whenn()
        val result = fixture.sut(requestUserId, updateModel)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(
                match {
                    it.name?.length == Business.MAX_NAME_LENGTH &&
                        it.description?.length == Business.MAX_DESCRIPTION_LENGTH &&
                        it.address?.length == Business.MAX_ADDRESS_LENGTH &&
                        it.socials?.firstOrNull()?.value?.length == Business.MAX_SOCIAL_LENGTH
                },
                any(),
            )
        }
    }

    @Test
    fun `should return success when null values are provided`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val updateModel = updateModel(socials = emptyList())

        whenn()
        val result = fixture.sut(requestUserId, updateModel)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(
                match {
                    it.name == null && it.description == null && it.address == null && it.socials?.isEmpty() == true
                },
                any(),
            )
        }
    }

    @Test
    fun `should publish business updated event with the updated business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val schedule = scheduleOf(DayOfWeek.MONDAY)
        val updatedBusiness = Business.stub(
            id = businessId,
            name = "New Name",
            address = "New Address",
            schedule = schedule,
        )
        coEvery { fixture.businessDataSource.updateBusiness(any(), any()) } returns updatedBusiness
        val updateModel = updateModel(
            id = businessId,
            name = "New Name",
            address = "New Address",
            timeZone = TimeZone.UTC,
            socials = emptyList(),
        )

        whenn()
        val result = fixture.sut(requestUserId, updateModel)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.Updated> {
                    it.business.id == updatedBusiness.id &&
                        it.business.name == updatedBusiness.name &&
                        it.business.address == updatedBusiness.address &&
                        it.business.timeZone == updatedBusiness.timeZone
                },
                any(),
            )
        }
    }

    @Test
    fun `should return failure when active day has no work hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = emptyMap(),
        )

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ActiveDayWithoutWorkHours)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when a working range starts and ends at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(9, 0), LocalTime(9, 0)))),
        )

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.EmptyWorkHourRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when day off range start date is after end date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 31), LocalDate(2099, 12, 30)))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = scheduleOf(DayOfWeek.MONDAY), dayOffs = dayOffs))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.InvalidDayOffRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return success when day off range covers a single day`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val singleDay = LocalDate(2099, 12, 30)
        val dayOffs = listOf(DayOffRange(singleDay, singleDay))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = scheduleOf(DayOfWeek.MONDAY), dayOffs = dayOffs))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(
                match {
                    it.schedule?.dayOffs == dayOffs
                },
                any(),
            )
        }
    }

    @Test
    fun `should return failure when an extra working day has no work hours`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = withExtraWorkDays(ExtraWorkDay(today, emptyList()))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ExtraWorkDayWithoutWorkHours)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when an extra working day range starts and ends at the same time`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val empty = WorkHour(LocalTime(10, 0), LocalTime(10, 0))
        val schedule = withExtraWorkDays(ExtraWorkDay(today, listOf(empty)))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.EmptyWorkHourRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when two extra working days fall on one date`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = withExtraWorkDays(ExtraWorkDay(today, sundayShift), ExtraWorkDay(today, sundayShift))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.DuplicateExtraWorkDay)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should return failure when there are more extra working days than allowed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val days = (0..Schedule.MAX_EXTRA_WORK_DAYS).map {
            ExtraWorkDay(today.plus(DatePeriod(days = it)), sundayShift)
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = withExtraWorkDays(*days.toTypedArray())))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ExtraWorkDaysLimitReached)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should store as many extra working days as allowed`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val days = (1..Schedule.MAX_EXTRA_WORK_DAYS).map {
            ExtraWorkDay(today.plus(DatePeriod(days = it)), sundayShift)
        }
        val schedule = withExtraWorkDays(*days.toTypedArray())

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(match { it.schedule?.extraWorkDays == days }, any())
        }
    }

    @Test
    fun `should store an extra working day of today`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val schedule = withExtraWorkDays(ExtraWorkDay(today, sundayShift))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.businessDataSource.getBusinessById(any()) }
    }

    @Test
    fun `should return failure when a new extra working day is before today`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        fixture.givenStoredSchedule(businessId, scheduleOf(DayOfWeek.MONDAY))
        val schedule = withExtraWorkDays(ExtraWorkDay(yesterday, sundayShift))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ExtraWorkDayInPast)
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should keep a past extra working day that is already stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val stored = withExtraWorkDays(ExtraWorkDay(yesterday, sundayShift))
        fixture.givenStoredSchedule(businessId, stored)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, schedule = stored))

        then()
        assertTrue(result.isSuccess)
    }

    @Test
    fun `should tell a past extra working day by the business time zone`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.clock.now = Instant.parse("2027-03-10T23:30:00Z")
        val businessId = Uuid.random()
        coEvery { fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
            LockedBusiness.stub(timeZone = TimeZone.of("Europe/Kyiv"))
        fixture.givenStoredSchedule(businessId, scheduleOf(DayOfWeek.MONDAY))
        val schedule = withExtraWorkDays(ExtraWorkDay(today, sundayShift))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ExtraWorkDayInPast)
    }

    @Test
    fun `should tell a past extra working day by the time zone the update sets`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.clock.now = Instant.parse("2027-03-10T23:30:00Z")
        val businessId = Uuid.random()
        fixture.givenStoredSchedule(businessId, scheduleOf(DayOfWeek.MONDAY))
        val schedule = withExtraWorkDays(ExtraWorkDay(today, sundayShift))
        val model = updateModel(id = businessId, schedule = schedule, timeZone = TimeZone.of("Europe/Kyiv"))

        whenn()
        val result = fixture.sut(requestUserId, model)

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ExtraWorkDayInPast)
    }

    @Test
    fun `should check the permission before looking for past extra working days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission.NONE)
        val schedule = withExtraWorkDays(ExtraWorkDay(yesterday, sundayShift))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.businessDataSource.getBusinessById(any()) }
    }

    @Test
    fun `should give the followers the working week without the extra working days`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val schedule = withExtraWorkDays(ExtraWorkDay(today, sundayShift))

        whenn()
        fixture.sut(requestUserId, updateModel(id = businessId, schedule = schedule))

        then()
        coVerify(exactly = 1) {
            fixture.employeeDataSource.replaceWorkingWeekOfFollowers(businessId, scheduleOf(DayOfWeek.MONDAY))
        }
    }

    @Test
    fun `should publish the updated schedule and day offs on the updated event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val schedule = scheduleOf(DayOfWeek.SATURDAY)
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31)))
        val updatedBusiness = Business.stub(id = businessId, schedule = schedule.copy(dayOffs = dayOffs))
        val workingSaturday = DayOfWeekSchedule(
            workingTime = listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0))),
            isActive = true,
        )
        coEvery { fixture.businessDataSource.updateBusiness(any(), any()) } returns updatedBusiness

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, schedule = schedule, dayOffs = dayOffs))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.Updated> {
                    it.business.id == businessId &&
                        it.business.schedule[DayOfWeek.SATURDAY] == workingSaturday &&
                        !it.business.schedule[DayOfWeek.MONDAY].isActive &&
                        it.business.schedule.dayOffs == dayOffs
                },
                any(),
            )
        }
    }

    @Test
    fun `should publish the stored schedule when the update does not change it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val schedule = scheduleOf(DayOfWeek.MONDAY)
        coEvery { fixture.businessDataSource.updateBusiness(any(), any()) } returns
            Business.stub(id = businessId, schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.Updated> {
                    it.business.schedule[DayOfWeek.MONDAY].isActive
                },
                any(),
            )
        }
    }

    @Test
    fun `should publish the event with the timestamp persisted on the business row`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val persistedAt = slot<Instant>()
        coEvery {
            fixture.businessDataSource.updateBusiness(any(), capture(persistedAt))
        } returns Business.stub(id = businessId)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.eventProducer.send(
                match<BusinessEvent.Updated> { it.updatedAt == persistedAt.captured },
                any(),
            )
        }
    }

    @Test
    fun `should publish exactly one event per update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val schedule = scheduleOf(DayOfWeek.MONDAY)
        coEvery { fixture.businessDataSource.updateBusiness(any(), any()) } returns
            Business.stub(id = businessId, schedule = schedule)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, schedule = schedule))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.eventProducer.send(any(BusinessEvent.Updated::class), any()) }
    }

    @Test
    fun `should return failure when user has no update permission for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(name = "New Name"))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should return failure when user has no permission record for the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission.NONE)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(name = "New Name"))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
    }

    @Test
    fun `should not update business or publish event when user has no update permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(name = "New Name", schedule = scheduleOf(DayOfWeek.MONDAY)))

        then()
        assertEquals(false, result.isSuccess)
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any(BusinessEvent.Updated::class), any()) }
    }

    @Test
    fun `should assert update permission against the business from the update model`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.BUSINESS)
        }
    }

    @Test
    fun `should not update business when schedule is invalid`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val schedule = Schedule(workingDays = listOf(DayOfWeek.MONDAY), workingHours = emptyMap())

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = schedule))

        then()
        assertEquals(false, result.isSuccess)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should change the currency when the business has no services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.hasServices(businessId) } returns false
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "EUR"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.businessDataSource.updateBusiness(match { it.currencyCode == "EUR" }, any()) }
    }

    @Test
    fun `should return failure when changing the currency of a business that has services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.hasServices(businessId) } returns true
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "EUR"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.CurrencyLocked)
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
        coVerify(exactly = 0) { fixture.eventProducer.send(any(BusinessEvent.Updated::class), any()) }
    }

    @Test
    fun `should accept the stored currency unchanged when the business has services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.hasServices(businessId) } returns true
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name", currencyCode = "USD"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.businessDataSource.updateBusiness(match { it.currencyCode == "USD" }, any()) }
    }

    @Test
    fun `should return failure when currency code is not a supported currency`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.hasServices(businessId) } returns false
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "USDD"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.InvalidCurrency)
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should return not found when changing the currency of an unknown business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "EUR"))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessPermissionDataSource.getPermission(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should lock the business before the permission read when the currency is not sent`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name"))

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.BUSINESS)
            fixture.businessDataSource.updateBusiness(any(), any())
        }
    }

    @Test
    fun `should return not found when updating an unknown business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns null
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, name = "New Name"))

        then()
        assertTrue(result.exceptionOrNull() is Error.NotFound)
        coVerify(exactly = 0) { fixture.businessPermissionDataSource.getPermission(any(), any(), any()) }
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should not check services or update when user lacks update permission to change the currency`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            grantPermission(ResourcePermission(view = true, update = false, delete = false))
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "EUR"))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.serviceDataSource.hasServices(any()) }
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should lock the business before any other read when the currency is sent`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("USD")
            coEvery { serviceDataSource.hasServices(businessId) } returns false
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "EUR"))

        then()
        assertTrue(result.isSuccess)
        coVerifyOrder {
            fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE)
            fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.BUSINESS)
            fixture.serviceDataSource.hasServices(businessId)
            fixture.businessDataSource.updateBusiness(any(), any())
        }
    }

    @Test
    fun `should allow replacing an unsupported stored currency even when the business has services`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("usd")
            coEvery { serviceDataSource.hasServices(businessId) } returns true
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "USD"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { fixture.businessDataSource.updateBusiness(match { it.currencyCode == "USD" }, any()) }
    }

    @Test
    fun `should return failure when replacing an unsupported stored currency with an unsupported one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val businessId = Uuid.random()
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE) } returns
                LockedBusiness.stub("usd")
        }

        whenn()
        val result = fixture.sut(requestUserId, updateModel(id = businessId, currencyCode = "XXX"))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.InvalidCurrency)
        coVerify(exactly = 0) { fixture.businessDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should reject client data retention shorter than the minimum`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(clientDataRetentionMonths = 11))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ClientDataRetentionOutOfRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should reject client data retention longer than the maximum`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(clientDataRetentionMonths = 121))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ClientDataRetentionOutOfRange)
        coVerify(exactly = 0) { fixture.transactionManager.transaction<Any>(any()) }
    }

    @Test
    fun `should store client data retention equal to the minimum`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val model = updateModel(clientDataRetentionMonths = 12)

        whenn()
        val result = fixture.sut(requestUserId, model)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(match { it.clientDataRetentionMonths == 12 }, any())
        }
    }

    @Test
    fun `should store client data retention equal to the maximum`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val model = updateModel(clientDataRetentionMonths = 120)

        whenn()
        val result = fixture.sut(requestUserId, model)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.businessDataSource.updateBusiness(match { it.clientDataRetentionMonths == 120 }, any())
        }
    }

    @Test
    fun `should reject an invalid input before checking the permission`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.grantPermission(ResourcePermission.NONE)

        whenn()
        val result = fixture.sut(requestUserId, updateModel(clientDataRetentionMonths = 1))

        then()
        assertTrue(result.exceptionOrNull() is UpdateBusiness.Error.ClientDataRetentionOutOfRange)
        coVerify(exactly = 0) { fixture.businessPermissionDataSource.getPermission(any(), any(), any()) }
    }

    @Test
    fun `should give the working week of a sent schedule to the employees who follow it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        val businessId = Uuid.random()
        val dayOffs = listOf(DayOffRange(LocalDate(2027, 1, 1), LocalDate(2027, 1, 7)))
        val update = updateModel(id = businessId, schedule = scheduleOf(DayOfWeek.SUNDAY), dayOffs = dayOffs)

        whenn()
        val result = fixture.sut(requestUserId, update)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.employeeDataSource.replaceWorkingWeekOfFollowers(
                businessId,
                match { it.activeDays() == listOf(DayOfWeek.SUNDAY) && it.dayOffs.isEmpty() },
            )
        }
    }

    @Test
    fun `should give the followers the working week after the lock and the permission and before the event`() =
        runUnitTest {
            given()
            val fixture = SutFixture()
            fixture.transactionManager.mockTransaction()
            val businessId = Uuid.random()

            whenn()
            val result = fixture.sut(
                requestUserId,
                updateModel(id = businessId, schedule = scheduleOf(DayOfWeek.SUNDAY)),
            )

            then()
            assertTrue(result.isSuccess)
            coVerifyOrder {
                fixture.businessDataSource.lockBusiness(businessId, RowLock.EXCLUSIVE)
                fixture.businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.BUSINESS)
                fixture.businessDataSource.updateBusiness(any(), any())
                fixture.employeeDataSource.replaceWorkingWeekOfFollowers(businessId, any())
                fixture.eventProducer.send(any(BusinessEvent.Updated::class), any())
            }
        }

    @Test
    fun `should leave the followers as they are when the update carries no schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(name = "Renamed"))

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.employeeDataSource.replaceWorkingWeekOfFollowers(any(), any()) }
    }

    @Test
    fun `should leave the followers as they are when the user may not update the business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction()
        fixture.grantPermission(ResourcePermission(view = true, update = false, delete = false))

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = scheduleOf(DayOfWeek.SUNDAY)))

        then()
        assertTrue(result.exceptionOrNull() is Error.OperationNotAllowed)
        coVerify(exactly = 0) { fixture.employeeDataSource.replaceWorkingWeekOfFollowers(any(), any()) }
    }

    @Test
    fun `should save nothing when giving the followers the working week fails`() = runUnitTest {
        given()
        var rolledBack = false
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction(onRollback = { rolledBack = true })
        coEvery { fixture.employeeDataSource.replaceWorkingWeekOfFollowers(any(), any()) } throws Error.NotFound()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = scheduleOf(DayOfWeek.SUNDAY)))

        then()
        assertTrue(result.isFailure)
        assertTrue(rolledBack)
        coVerify(exactly = 0) { fixture.eventProducer.send(any(BusinessEvent.Updated::class), any()) }
    }

    @Test
    fun `should leave the followers as they are when the business update fails`() = runUnitTest {
        given()
        var rolledBack = false
        val fixture = SutFixture()
        fixture.transactionManager.mockTransaction(onRollback = { rolledBack = true })
        coEvery { fixture.businessDataSource.updateBusiness(any(), any()) } throws Error.NotFound()

        whenn()
        val result = fixture.sut(requestUserId, updateModel(schedule = scheduleOf(DayOfWeek.SUNDAY)))

        then()
        assertTrue(result.isFailure)
        assertTrue(rolledBack)
        coVerify(exactly = 0) { fixture.employeeDataSource.replaceWorkingWeekOfFollowers(any(), any()) }
    }
}
