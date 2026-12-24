package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessDashboardTable
import com.bookk.business.data.orm.table.BusinessDayOffTable
import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.business.data.orm.table.BusinessPermissionGrantsTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.BusinessWorkingHoursTable
import com.bookk.business.data.orm.table.ClientNameTokenTable
import com.bookk.business.data.orm.table.ClientTable
import com.bookk.business.data.orm.table.EmployeeCanProvideServiceTable
import com.bookk.business.data.orm.table.EmployeeDayOffTable
import com.bookk.business.data.orm.table.EmployeeExtraWorkDayTable
import com.bookk.business.data.orm.table.EmployeeTable
import com.bookk.business.data.orm.table.EmployeeWorkingHoursTable
import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessDemo
import com.bookk.business.domain.api.business.entity.BusinessLimits
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.employee.entity.Employee
import com.bookk.business.domain.datasource.LockedBusiness
import com.bookk.business.domain.datasource.RowLock
import com.bookk.core.data.test.countStatements
import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.domain.entity.DemoBusinessKind
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import library.schedule.DayOffRange
import library.schedule.ExtraWorkDay
import library.schedule.Schedule
import library.schedule.WorkHour
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class BusinessDataSourceImplTest {

    private class SutFixture {
        val db = createTestDatabase(
            BusinessTable,
            BusinessDashboardTable,
            BusinessPermissionGrantsTable,
            BusinessWorkingHoursTable,
            BusinessDayOffTable,
            BusinessExtraWorkDayTable,
            EmployeeTable,
            EmployeeCanProvideServiceTable,
            EmployeeWorkingHoursTable,
            EmployeeDayOffTable,
            EmployeeExtraWorkDayTable,
            ClientTable,
            ClientNameTokenTable,
        )
        val sut = BusinessDataSourceImpl()
        val contactCipher = testContactCipher()
        val employeeSut = EmployeeDataSourceImpl(contactCipher)
        val clientSut = ClientDataSourceImpl(contactCipher)
    }

    private fun updateModel(
        id: Uuid,
        name: String? = null,
        schedule: Schedule? = null,
        dayOffs: List<DayOffRange> = emptyList(),
        clientDataRetentionMonths: Int? = null,
    ) = BusinessUpdateModel(
        id = id,
        name = name,
        description = null,
        address = null,
        location = null,
        currencyCode = null,
        timeZone = null,
        socials = null,
        schedule = schedule?.copy(dayOffs = dayOffs),
        clientDataRetentionMonths = clientDataRetentionMonths,
    )

    @Test
    fun `should store whether a business is a demo`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val demo =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Demo", "EUR", TimeZone.UTC, demo = true) }
        val regular = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }

        then()
        assertEquals(true, suspendTransaction { fixture.sut.getBusinessById(demo.id) }?.demo)
        assertEquals(false, suspendTransaction { fixture.sut.getBusinessById(regular.id) }?.demo)
    }

    @Test
    fun `should store the demo details of a business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val details = BusinessDemo.stub(kind = DemoBusinessKind.EMPTY)

        whenn()
        val demo = suspendTransaction {
            fixture.sut.createBusiness(Uuid.random(), "Demo", "EUR", TimeZone.UTC, demo = true, demoDetails = details)
        }
        val regular = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }

        then()
        assertEquals(details, suspendTransaction { fixture.sut.getBusinessById(demo.id) }?.demoDetails)
        assertNull(suspendTransaction { fixture.sut.getBusinessById(regular.id) }!!.demoDetails)
    }

    @Test
    fun `should complete the demo details only of the owner's demo businesses without them`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val stored = BusinessDemo.stub(kind = DemoBusinessKind.BEAUTY)
        val missing = BusinessDemo.stub(kind = DemoBusinessKind.HEALTH)
        val complete = suspendTransaction {
            fixture.sut.createBusiness(ownerId, "Complete", "EUR", TimeZone.UTC, demo = true, demoDetails = stored)
        }
        val incomplete = suspendTransaction {
            fixture.sut.createBusiness(ownerId, "Incomplete", "EUR", TimeZone.UTC, demo = true)
        }
        val regular = suspendTransaction { fixture.sut.createBusiness(ownerId, "Salon", "EUR", TimeZone.UTC) }
        val other = suspendTransaction {
            fixture.sut.createBusiness(Uuid.random(), "Other demo", "EUR", TimeZone.UTC, demo = true)
        }

        whenn()
        suspendTransaction { fixture.sut.setMissingDemoDetails(ownerId, missing) }

        then()
        assertEquals(missing, suspendTransaction { fixture.sut.getBusinessById(incomplete.id) }?.demoDetails)
        assertEquals(stored, suspendTransaction { fixture.sut.getBusinessById(complete.id) }?.demoDetails)
        assertNull(suspendTransaction { fixture.sut.getBusinessById(regular.id) }!!.demoDetails)
        assertNull(suspendTransaction { fixture.sut.getBusinessById(other.id) }!!.demoDetails)
    }

    @Test
    fun `should create a business whose schedule is not set`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val regular = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }
        val demo =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Demo", "EUR", TimeZone.UTC, demo = true) }

        then()
        assertFalse(regular.scheduleSet)
        assertEquals(false, suspendTransaction { fixture.sut.getBusinessById(regular.id) }?.scheduleSet)
        assertEquals(false, suspendTransaction { fixture.sut.getBusinessById(demo.id) }?.scheduleSet)
    }

    @Test
    fun `should mark the schedule set when an update saves the default hours again`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, schedule = Schedule()), Clock.System.now())
        }

        then()
        assertTrue(updated.scheduleSet)
        assertEquals(true, suspendTransaction { fixture.sut.getBusinessById(created.id) }?.scheduleSet)
    }

    @Test
    fun `should leave the schedule not set when an update carries no schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }

        whenn()
        val updated = suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, name = "Renamed"), Clock.System.now())
        }

        then()
        assertFalse(updated.scheduleSet)
        assertEquals(false, suspendTransaction { fixture.sut.getBusinessById(created.id) }?.scheduleSet)
    }

    @Test
    fun `should keep the schedule set when a later update carries no schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, schedule = Schedule()), Clock.System.now())
        }

        whenn()
        suspendTransaction { fixture.sut.updateBusiness(updateModel(created.id, name = "Renamed"), Clock.System.now()) }

        then()
        assertEquals(true, suspendTransaction { fixture.sut.getBusinessById(created.id) }?.scheduleSet)
    }

    @Test
    fun `should return whether the schedule is set in the user businesses and the businesses by ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val set = suspendTransaction { fixture.sut.createBusiness(ownerId, "Set", "EUR", TimeZone.UTC) }
        val notSet = suspendTransaction { fixture.sut.createBusiness(ownerId, "Not set", "EUR", TimeZone.UTC) }
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(set.id, schedule = Schedule()), Clock.System.now())
        }

        whenn()
        val owned = suspendTransaction { fixture.sut.getUserBusinesses(ownerId) }.businesses
        val byIds = suspendTransaction { fixture.sut.getBusinessesByIds(listOf(set.id, notSet.id)) }

        then()
        val expected = mapOf(set.id to true, notSet.id to false)
        assertEquals(expected, owned.associate { it.id to it.scheduleSet })
        assertEquals(expected, byIds.associate { it.id to it.scheduleSet })
    }

    @Test
    fun `should end the demo of only the given owner's businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val details = BusinessDemo.stub()
        val owned = suspendTransaction {
            fixture.sut.createBusiness(ownerId, "Demo", "EUR", TimeZone.UTC, demo = true, demoDetails = details)
        }
        val other = suspendTransaction {
            fixture.sut.createBusiness(Uuid.random(), "Other demo", "EUR", TimeZone.UTC, demo = true)
        }

        whenn()
        suspendTransaction { fixture.sut.endDemoOfBusinessesOwnedBy(ownerId) }

        then()
        val ended = suspendTransaction { fixture.sut.getBusinessById(owned.id) }!!
        assertFalse(ended.demo)
        assertNull(ended.demoDetails)
        assertEquals(true, suspendTransaction { fixture.sut.getBusinessById(other.id) }?.demo)
    }

    @Test
    fun `should lock a business with the default limits when none are stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(created.id, RowLock.EXCLUSIVE) }

        then()
        assertEquals(BusinessLimits.stub(), locked!!.limits)
    }

    @Test
    fun `should lock a business with the limits stored for it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC) }
        suspendTransaction {
            BusinessTable.update({ BusinessTable.id eq created.id }) {
                it[maxEmployees] = 7
                it[maxClients] = 70
                it[maxServices] = 17
                it[maxServiceGroups] = 3
            }
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(created.id, RowLock.SHARED) }

        then()
        assertEquals(
            BusinessLimits(maxEmployees = 7, maxClients = 70, maxServices = 17, maxServiceGroups = 3),
            locked!!.limits,
        )
    }

    @Test
    fun `should create business and retrieve by id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val created = suspendTransaction {
            fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC)
        }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertNotNull(found)
        assertEquals("Salon", found!!.name)
        assertEquals("USD", found.currencyCode)
    }

    @Test
    fun `should return null when business not found`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val found = suspendTransaction { fixture.sut.getBusinessById(Uuid.random()) }

        then()
        assertNull(found)
    }

    @Test
    fun `should get each requested business with its own schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val first = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "First", "USD", TimeZone.UTC) }
        val second = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Second", "EUR", TimeZone.UTC) }
        suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Not requested", "USD", TimeZone.UTC) }
        val firstSchedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(8, 0), LocalTime(12, 0)))),
            dayOffs = listOf(DayOffRange(LocalDate(2099, 1, 1), LocalDate(2099, 1, 2))),
            extraWorkDays = listOf(
                ExtraWorkDay(LocalDate(2099, 1, 4), listOf(WorkHour(LocalTime(9, 0), LocalTime(13, 0)))),
            ),
        )
        val secondSchedule = Schedule(
            workingDays = listOf(DayOfWeek.SATURDAY),
            workingHours = mapOf(DayOfWeek.SATURDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
            dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31))),
        )
        suspendTransaction {
            fixture.sut.updateBusiness(
                updateModel(first.id, schedule = firstSchedule, dayOffs = firstSchedule.dayOffs),
                Clock.System.now(),
            )
            fixture.sut.updateBusiness(
                updateModel(second.id, schedule = secondSchedule, dayOffs = secondSchedule.dayOffs),
                Clock.System.now(),
            )
        }

        whenn()
        val found = suspendTransaction { fixture.sut.getBusinessesByIds(listOf(first.id, second.id, Uuid.random())) }

        then()
        assertEquals(setOf("First", "Second"), found.map { it.name }.toSet())
        assertEquals(firstSchedule, found.single { it.id == first.id }.schedule)
        assertEquals(secondSchedule, found.single { it.id == second.id }.schedule)
    }

    @Test
    fun `should get businesses by ids with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val single = listOf(fixture.createBusinessWithDayOff(Uuid.random()))
        val several = List(3) { fixture.createBusinessWithDayOff(Uuid.random()) }

        whenn()
        val singleQueries = suspendTransaction { countStatements { fixture.sut.getBusinessesByIds(single) } }
        val severalQueries = suspendTransaction { countStatements { fixture.sut.getBusinessesByIds(several) } }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    @Test
    fun `should get user businesses with a constant number of queries`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val singleOwnerId = Uuid.random()
        val severalOwnerId = Uuid.random()
        fixture.createBusinessWithDayOff(singleOwnerId)
        repeat(3) { fixture.createBusinessWithDayOff(severalOwnerId) }

        whenn()
        val singleQueries = suspendTransaction { countStatements { fixture.sut.getUserBusinesses(singleOwnerId) } }
        val severalQueries = suspendTransaction { countStatements { fixture.sut.getUserBusinesses(severalOwnerId) } }

        then()
        assertEquals(singleQueries, severalQueries)
    }

    private suspend fun SutFixture.createBusinessWithDayOff(ownerId: Uuid): Uuid {
        val created = suspendTransaction { sut.createBusiness(ownerId, "Salon", "USD", TimeZone.UTC) }
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31)))
        val extraWorkDays = listOf(ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE)))
        val schedule = created.schedule.copy(extraWorkDays = extraWorkDays)
        suspendTransaction {
            sut.updateBusiness(
                updateModel(created.id, schedule = schedule, dayOffs = dayOffs),
                Clock.System.now(),
            )
        }
        return created.id
    }

    @Test
    fun `should get no businesses for no ids`() = runUnitTest {
        given()
        val fixture = SutFixture()
        suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }

        whenn()
        val found = suspendTransaction { fixture.sut.getBusinessesByIds(emptyList()) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should return the stored currency when locking an existing business exclusively`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction {
            fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC)
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(created.id, RowLock.EXCLUSIVE) }

        then()
        assertEquals(LockedBusiness.stub("EUR"), locked)
    }

    @Test
    fun `should return the stored time zone when locking an existing business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val warsaw = TimeZone.of("Europe/Warsaw")
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", warsaw) }

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(created.id, RowLock.EXCLUSIVE) }

        then()
        assertEquals(warsaw, locked!!.timeZone)
    }

    @Test
    fun `should return the stored currency when locking an existing business shared`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction {
            fixture.sut.createBusiness(Uuid.random(), "Salon", "EUR", TimeZone.UTC)
        }

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(created.id, RowLock.SHARED) }

        then()
        assertEquals(LockedBusiness.stub("EUR"), locked)
    }

    @Test
    fun `should not lock an unknown business`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val locked = suspendTransaction { fixture.sut.lockBusiness(Uuid.random(), RowLock.EXCLUSIVE) }

        then()
        assertNull(locked)
    }

    @Test
    fun `should let one user own several businesses`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }

        whenn()
        val second = suspendTransaction { fixture.sut.createBusiness(userId, "Barbershop", "USD", TimeZone.UTC) }

        then()
        assertTrue(suspendTransaction { fixture.sut.isOwner(userId, second.id) })
    }

    @Test
    fun `should count only the businesses the user owns`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        suspendTransaction {
            fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC)
            fixture.sut.createBusiness(userId, "Barbershop", "USD", TimeZone.UTC)
            val employer = fixture.sut.createBusiness(Uuid.random(), "Employer", "USD", TimeZone.UTC)
            fixture.employeeSut.createEmployee(Employee.stub(businessId = employer.id, userId = userId))
        }

        whenn()
        val count = suspendTransaction { fixture.sut.countBusinessesOwnedBy(userId) }

        then()
        assertEquals(2L, count)
    }

    @Test
    fun `should count no businesses for a user who owns none`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val count = suspendTransaction { fixture.sut.countBusinessesOwnedBy(Uuid.random()) }

        then()
        assertEquals(0L, count)
    }

    @Test
    fun `should report user as owner of the business they created`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }

        whenn()
        val isOwner = suspendTransaction { fixture.sut.isOwner(userId, business.id) }

        then()
        assertTrue(isOwner)
    }

    @Test
    fun `should not report user as owner of another users business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val otherUserId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(ownerId, "Salon", "USD", TimeZone.UTC) }
        suspendTransaction { fixture.sut.createBusiness(otherUserId, "Barber", "USD", TimeZone.UTC) }

        whenn()
        val isOwner = suspendTransaction { fixture.sut.isOwner(otherUserId, business.id) }

        then()
        assertFalse(isOwner)
    }

    @Test
    fun `should expose the creating user as the business owner`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }

        whenn()
        val business = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals(userId, created.ownerId)
        assertEquals(userId, business?.ownerId)
    }

    @Test
    fun `should create business with default working schedule`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()

        whenn()
        val created = suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }

        then()
        assertEquals(
            DayOfWeek.entries.filter { it < DayOfWeek.SATURDAY },
            created.schedule.activeDays().sorted(),
        )
        assertEquals(
            listOf(WorkHour(LocalTime(9, 0), LocalTime(17, 0))),
            created.schedule[DayOfWeek.MONDAY].workingTime,
        )
        assertTrue(created.schedule.dayOffs.isEmpty())
    }

    @Test
    fun `should update business schedule and day offs`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.SATURDAY),
            workingHours = mapOf(
                DayOfWeek.SATURDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0))),
            ),
        )
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31)))

        whenn()
        suspendTransaction {
            fixture.sut.updateBusiness(
                updateModel(created.id, schedule = schedule, dayOffs = dayOffs),
                Clock.System.now(),
            )
        }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals(listOf(DayOfWeek.SATURDAY), found!!.schedule.activeDays())
        assertEquals(LocalTime(10, 0), found.schedule[DayOfWeek.SATURDAY].workingTime.single().from)
        assertEquals(LocalTime(14, 0), found.schedule[DayOfWeek.SATURDAY].workingTime.single().to)
        assertEquals(dayOffs, found.schedule.dayOffs)
    }

    @Test
    fun `should replace the extra working days of a business with an update`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val first = ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE))
        val second = ExtraWorkDay(
            LocalDate(2099, 12, 28),
            listOf(WorkHour(LocalTime(8, 0), LocalTime(11, 0)), WorkHour(LocalTime(12, 0), LocalTime(15, 0))),
        )
        val withFirst = created.schedule.copy(extraWorkDays = listOf(first))
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, schedule = withFirst), Clock.System.now())
        }

        whenn()
        val updated = suspendTransaction {
            val withSecond = created.schedule.copy(extraWorkDays = listOf(second))
            fixture.sut.updateBusiness(updateModel(created.id, schedule = withSecond), Clock.System.now())
        }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals(listOf(second.date), updated.schedule.extraWorkDays.map { it.date })
        assertEquals(second.date, found!!.schedule.extraWorkDays.single().date)
        assertEquals(second.workingTime.toSet(), found.schedule.extraWorkDays.single().workingTime.toSet())
    }

    @Test
    fun `should persist working hours under the day they are keyed under`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.MONDAY),
            workingHours = mapOf(DayOfWeek.MONDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
        )

        whenn()
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, schedule = schedule), Clock.System.now())
        }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals(listOf(DayOfWeek.MONDAY), found!!.schedule.activeDays())
        assertEquals(LocalTime(10, 0), found.schedule[DayOfWeek.MONDAY].workingTime.single().from)
        assertTrue(found.schedule[DayOfWeek.FRIDAY].workingTime.isEmpty())
    }

    @Test
    fun `should persist the supplied updated at on the business row`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val updatedAt = Instant.fromEpochMilliseconds(1_700_000_000_000)

        whenn()
        suspendTransaction { fixture.sut.updateBusiness(updateModel(created.id, name = "New name"), updatedAt) }
        val stored = suspendTransaction {
            BusinessTable.select(BusinessTable.updatedAt)
                .where { BusinessTable.id eq created.id }
                .single()[BusinessTable.updatedAt]
        }

        then()
        assertEquals(updatedAt, stored)
    }

    @Test
    fun `should keep schedule when update does not contain it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }

        whenn()
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, name = "New name"), Clock.System.now())
        }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals("New name", found!!.name)
        assertEquals(created.schedule.activeDays().sorted(), found.schedule.activeDays().sorted())
        assertEquals(
            created.schedule[DayOfWeek.MONDAY].workingTime,
            found.schedule[DayOfWeek.MONDAY].workingTime,
        )
    }

    @Test
    fun `should delete day offs and extra working days in the past`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val future = DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31))
        val futureExtraWorkDay = ExtraWorkDay(LocalDate(2099, 12, 27), listOf(WorkHour.NINE_TO_FIVE))
        val pastExtraWorkDay = ExtraWorkDay(LocalDate(2020, 1, 5), listOf(WorkHour.NINE_TO_FIVE))
        val schedule = created.schedule.copy(extraWorkDays = listOf(pastExtraWorkDay, futureExtraWorkDay))
        suspendTransaction {
            fixture.sut.updateBusiness(
                updateModel(
                    created.id,
                    schedule = schedule,
                    dayOffs = listOf(DayOffRange(LocalDate(2020, 1, 1), LocalDate(2020, 1, 2)), future),
                ),
                Clock.System.now(),
            )
        }

        whenn()
        suspendTransaction { fixture.sut.deletePastScheduleDays() }
        val found = suspendTransaction { fixture.sut.getBusinessById(created.id) }

        then()
        assertEquals(listOf(future), found!!.schedule.dayOffs)
        assertEquals(listOf(futureExtraWorkDay), found.schedule.extraWorkDays)
    }

    @Test
    fun `should retrieve dashboard business for user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.createBusiness(userId, "Dashboard Salon", "USD", TimeZone.UTC) }

        whenn()
        val dashboard = suspendTransaction { fixture.sut.getDashboardBusiness(userId) }

        then()
        assertNotNull(dashboard)
        assertEquals(created.id, dashboard!!.id)
    }

    @Test
    fun `should return null dashboard for unknown user`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val dashboard = suspendTransaction { fixture.sut.getDashboardBusiness(Uuid.random()) }

        then()
        assertNull(dashboard)
    }

    @Test
    fun `should set the dashboard business for a user`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }
        val otherBusiness =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Other Salon", "USD", TimeZone.UTC) }

        whenn()
        suspendTransaction { fixture.sut.setDashboardBusiness(userId, otherBusiness.id) }
        val dashboard = suspendTransaction { fixture.sut.getDashboardBusiness(userId) }

        then()
        assertNotNull(dashboard)
        assertEquals(otherBusiness.id, dashboard!!.id)
        assertNotEquals(created.id, dashboard.id)
    }

    @Test
    fun `should get user businesses with dashboard id`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val created = suspendTransaction { fixture.sut.createBusiness(userId, "Salon", "USD", TimeZone.UTC) }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertEquals(1, result.businesses.size)
        assertEquals(created.id, result.dashboardId)
    }

    @Test
    fun `should include businesses where user is an employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val ownBusiness = suspendTransaction { fixture.sut.createBusiness(userId, "Own Salon", "USD", TimeZone.UTC) }
        val otherBusiness =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Other Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.employeeSut.createEmployee(Employee.stub(businessId = otherBusiness.id, userId = userId))
        }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertEquals(setOf(ownBusiness.id, otherBusiness.id), result.businesses.map { it.id }.toSet())
    }

    @Test
    fun `should not duplicate a business the user both owns and is employed at`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(userId, "Own Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.employeeSut.createEmployee(Employee.stub(businessId = business.id, userId = userId))
        }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertEquals(listOf(business.id), result.businesses.map { it.id })
    }

    @Test
    fun `should exclude businesses where the user is a suspended employee`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val ownBusiness = suspendTransaction { fixture.sut.createBusiness(userId, "Own Salon", "USD", TimeZone.UTC) }
        val activeBusiness =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Active Salon", "USD", TimeZone.UTC) }
        val suspendedBusiness =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Suspended Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.employeeSut.createEmployee(Employee.stub(businessId = activeBusiness.id, userId = userId))
            val suspended = fixture.employeeSut.createEmployee(
                Employee.stub(businessId = suspendedBusiness.id, userId = userId),
            )
            fixture.employeeSut.setSuspendedAt(suspended.id, Instant.fromEpochMilliseconds(1))
        }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertEquals(setOf(ownBusiness.id, activeBusiness.id), result.businesses.map { it.id }.toSet())
    }

    @Test
    fun `should include a business again once the employee is reinstated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            val employee = fixture.employeeSut.createEmployee(Employee.stub(businessId = business.id, userId = userId))
            fixture.employeeSut.setSuspendedAt(employee.id, Instant.fromEpochMilliseconds(1))
            fixture.employeeSut.setSuspendedAt(employee.id, null)
        }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertEquals(listOf(business.id), result.businesses.map { it.id })
    }

    @Test
    fun `should not return a dashboard id pointing at a business where the user is suspended`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            val employee = fixture.employeeSut.createEmployee(Employee.stub(businessId = business.id, userId = userId))
            fixture.sut.setDashboardBusiness(userId, business.id)
            fixture.employeeSut.setSuspendedAt(employee.id, Instant.fromEpochMilliseconds(1))
        }

        whenn()
        val result = suspendTransaction { fixture.sut.getUserBusinesses(userId) }

        then()
        assertTrue(result.businesses.isEmpty())
        assertNull(result.dashboardId)
    }

    @Test
    fun `should return no dashboard business when the user is suspended there`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            val employee = fixture.employeeSut.createEmployee(Employee.stub(businessId = business.id, userId = userId))
            fixture.sut.setDashboardBusiness(userId, business.id)
            fixture.employeeSut.setSuspendedAt(employee.id, Instant.fromEpochMilliseconds(1))
        }

        whenn()
        val dashboard = suspendTransaction { fixture.sut.getDashboardBusiness(userId) }

        then()
        assertNull(dashboard)
    }

    @Test
    fun `should return the dashboard business again once the employee is reinstated`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val userId = Uuid.random()
        val business = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            val employee = fixture.employeeSut.createEmployee(Employee.stub(businessId = business.id, userId = userId))
            fixture.sut.setDashboardBusiness(userId, business.id)
            fixture.employeeSut.setSuspendedAt(employee.id, Instant.fromEpochMilliseconds(1))
            fixture.employeeSut.setSuspendedAt(employee.id, null)
        }

        whenn()
        val dashboard = suspendTransaction { fixture.sut.getDashboardBusiness(userId) }

        then()
        assertEquals(business.id, dashboard?.id)
    }

    @Test
    fun `should give the ids of the user's businesses only`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerId = Uuid.random()
        val salon = suspendTransaction { fixture.sut.createBusiness(ownerId, "Salon", "USD", TimeZone.UTC) }
        suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC) }

        whenn()
        val found = suspendTransaction { fixture.sut.getUserBusinessIdsForUpdate(ownerId) }

        then()
        assertEquals(listOf(salon.id), found)
    }

    @Test
    fun `should give no business ids when the user owns no business`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val found = suspendTransaction { fixture.sut.getUserBusinessIdsForUpdate(Uuid.random()) }

        then()
        assertTrue(found.isEmpty())
    }

    @Test
    fun `should delete the given businesses with their clients and keep the others`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val salon = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        val other = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Other", "USD", TimeZone.UTC) }
        val salonClient = suspendTransaction {
            fixture.clientSut.createDetachedClient(salon.id, Client.Detached.stub(email = "a@example.com"))
        }
        val otherClient = suspendTransaction {
            fixture.clientSut.createDetachedClient(other.id, Client.Detached.stub(email = "b@example.com"))
        }

        whenn()
        suspendTransaction { fixture.sut.deleteBusinesses(listOf(salon.id)) }

        then()
        assertNull(suspendTransaction { fixture.sut.getBusinessById(salon.id) })
        assertNull(suspendTransaction { fixture.clientSut.getClientById(salon.id, salonClient.id) })
        assertNotNull(suspendTransaction { fixture.sut.getBusinessById(other.id) })
        assertNotNull(suspendTransaction { fixture.clientSut.getClientById(other.id, otherClient.id) })
    }

    @Test
    fun `should give a new business the default client data retention`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }

        then()
        assertEquals(
            Business.DEFAULT_CLIENT_DATA_RETENTION_MONTHS,
            suspendTransaction {
                fixture.sut.getBusinessById(created.id)
            }?.clientDataRetentionMonths,
        )
    }

    @Test
    fun `should update client data retention`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }

        whenn()
        val updated =
            suspendTransaction {
                fixture.sut.updateBusiness(updateModel(created.id, clientDataRetentionMonths = 18), Clock.System.now())
            }

        then()
        assertEquals(18, updated.clientDataRetentionMonths)
        assertEquals(18, suspendTransaction { fixture.sut.getBusinessById(created.id) }?.clientDataRetentionMonths)
    }

    @Test
    fun `should keep client data retention when update omits it`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val created = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Salon", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.sut.updateBusiness(updateModel(created.id, clientDataRetentionMonths = 60), Clock.System.now())
        }

        whenn()
        val updated =
            suspendTransaction {
                fixture.sut.updateBusiness(updateModel(created.id, name = "Renamed"), Clock.System.now())
            }

        then()
        assertEquals(60, updated.clientDataRetentionMonths)
    }

    @Test
    fun `should list the client data retention of every business`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val shortRetention =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Short", "USD", TimeZone.UTC) }
        val longRetention =
            suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Long", "USD", TimeZone.UTC) }
        suspendTransaction {
            fixture.sut.updateBusiness(
                updateModel(shortRetention.id, clientDataRetentionMonths = 12),
                Clock.System.now(),
            )
            fixture.sut.updateBusiness(
                updateModel(longRetention.id, clientDataRetentionMonths = 120),
                Clock.System.now(),
            )
        }

        whenn()
        val retention = suspendTransaction { fixture.sut.getClientDataRetentionMonths() }

        then()
        assertEquals(mapOf(shortRetention.id to 12, longRetention.id to 120), retention)
    }

    @Test
    fun `should return the new schedule from an update that follows a read in the same transaction`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val business = suspendTransaction { fixture.sut.createBusiness(Uuid.random(), "Read", "USD", TimeZone.UTC) }
        val schedule = Schedule(
            workingDays = listOf(DayOfWeek.SUNDAY),
            workingHours = mapOf(DayOfWeek.SUNDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
        )
        val dayOffs = listOf(DayOffRange(LocalDate(2027, 1, 1), LocalDate(2027, 1, 7)))

        whenn()
        val updated = suspendTransaction {
            fixture.sut.getBusinessById(business.id)
            fixture.sut.updateBusiness(
                updateModel(business.id, schedule = schedule, dayOffs = dayOffs),
                Clock.System.now(),
            )
        }

        then()
        assertTrue(updated.schedule.sameAs(schedule.copy(dayOffs = dayOffs)))
    }
}
