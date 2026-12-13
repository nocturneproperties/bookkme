package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.BusinessSnapshot
import com.bookk.appointments.domain.datasource.AppointmentSubscriptionDataSource
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.datasource.transaction.mockTransaction
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.BusinessDTO
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import library.schedule.DayOffRange
import library.schedule.Schedule
import library.schedule.WorkHour
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UpdateBusinessInformationTest {

    private class SutFixture {
        val subscriptionDataSource = mockk<AppointmentSubscriptionDataSource>()
        val transactionManager = mockk<TransactionManager>()
        val sut = UpdateBusinessInformation(subscriptionDataSource, transactionManager)
    }

    private val updatedAt = Instant.fromEpochMilliseconds(1000)

    private val saturdaySchedule = Schedule(
        workingDays = listOf(DayOfWeek.SATURDAY),
        workingHours = mapOf(DayOfWeek.SATURDAY to listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))),
        dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31))),
    )

    @Test
    fun `should update business information and schedule from event`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(schedule = saturdaySchedule)
        val saturdayHours = listOf(WorkHour(LocalTime(10, 0), LocalTime(14, 0)))
        val dayOffs = listOf(DayOffRange(LocalDate(2099, 12, 30), LocalDate(2099, 12, 31)))
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        val result = fixture.sut.invoke(dto, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(
                match {
                    it.id == dto.id &&
                        it.name == dto.name &&
                        it.address == dto.address &&
                        it.timeZone == dto.timeZone &&
                        it.schedule.activeDays() == listOf(DayOfWeek.SATURDAY) &&
                        it.schedule[DayOfWeek.SATURDAY].workingTime == saturdayHours &&
                        it.schedule.dayOffs == dayOffs
                },
                updatedAt,
            )
        }
    }

    @Test
    fun `should return failure when datasource throws`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(schedule = saturdaySchedule)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } throws RuntimeException("db error")
        }

        whenn()
        val result = fixture.sut.invoke(dto, updatedAt)

        then()
        assertTrue(result.isFailure)
    }

    @Test
    fun `should keep the owner the business sends`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val ownerUserId = Uuid.random()
        val dto = BusinessDTO.stub(ownerUserId = ownerUserId)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        fixture.sut.invoke(dto, updatedAt)

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(match { it.ownerUserId == ownerUserId }, updatedAt)
        }
    }

    @Test
    fun `should pass on the business currency`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(currencyCode = "PLN")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        fixture.sut.invoke(dto, updatedAt)

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(match { it.currency == "PLN" }, updatedAt)
        }
        coVerify(exactly = 0) { fixture.subscriptionDataSource.getBusinessSnapshot(any()) }
    }

    @Test
    fun `should keep the stored currency for a business sent without one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(currencyCode = "")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.getBusinessSnapshot(dto.id) } returns
                BusinessSnapshot.stub(id = dto.id, currency = "UAH")
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        val result = fixture.sut.invoke(dto, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(match { it.currency == "UAH" }, updatedAt)
        }
    }

    @Test
    fun `should skip a business sent without a currency that is not stored`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(currencyCode = "")
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.getBusinessSnapshot(dto.id) } returns null
        }

        whenn()
        val result = fixture.sut.invoke(dto, updatedAt)

        then()
        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { fixture.subscriptionDataSource.updateBusiness(any(), any()) }
    }

    @Test
    fun `should pass on whether the business is still a demo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(demo = false)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        fixture.sut.invoke(dto, updatedAt)

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(match { !it.demo }, updatedAt)
        }
    }

    @Test
    fun `should pass on that the business is a demo`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val dto = BusinessDTO.stub(demo = true)
        with(fixture) {
            transactionManager.mockTransaction()
            coEvery { subscriptionDataSource.updateBusiness(any(), any()) } returns Unit
        }

        whenn()
        fixture.sut.invoke(dto, updatedAt)

        then()
        coVerify(exactly = 1) {
            fixture.subscriptionDataSource.updateBusiness(match { it.demo }, updatedAt)
        }
    }
}
