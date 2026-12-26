package com.bookk.business.domain.impl.operation.appointment

import com.bookk.business.domain.api.appointment.entity.AppointmentBookingContext
import com.bookk.business.domain.api.appointment.operation.GetAppointmentBookingContext
import com.bookk.business.domain.api.appointment.operation.GetAppointmentBookingContext.Error
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.business.domain.datasource.EmployeeDataSource
import com.bookk.business.domain.datasource.ServiceDataSource
import com.bookk.business.domain.impl.operation.getServicesExpanded
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.business.client.api.event.ClientDetails
import com.bookk.server.user.client.UserClient
import kotlin.uuid.Uuid

internal class GetAppointmentBookingContextImpl(
    private val employeeDataSource: EmployeeDataSource,
    private val clientDataSource: ClientDataSource,
    private val serviceDataSource: ServiceDataSource,
    private val userClient: UserClient,
    private val transactionManager: TransactionManager,
    private val eventProducer: StandardEventProducer,
) : GetAppointmentBookingContext {
    override suspend fun invoke(
        businessId: Uuid,
        employeeId: Uuid,
        userId: Uuid,
        serviceIds: List<Uuid>,
    ): Result<AppointmentBookingContext> {
        if (serviceIds.isEmpty()) return Result.failure(Error.EmptyServiceList())

        return transactionManager.transaction {
            val employee = employeeDataSource.getEmployee(businessId, employeeId) ?: throw Error.EmployeeNotFound()
            if (employee.isSuspended) throw Error.EmployeeSuspended()
            if (employee.isLeaving) throw Error.EmployeeLeaving()
            val client = clientDataSource.getClientByUserId(businessId, userId) ?: attachClient(businessId, userId)
            if (client.isSuspended) throw Error.ClientSuspended()

            val services = getServices(businessId, serviceIds)
            AppointmentBookingContext.of(employee, client, services)
        }
    }

    private suspend fun attachClient(businessId: Uuid, userId: Uuid): Client {
        val profile = getProfile(userId)
        val placeholder = findPlaceholder(businessId, profile.email)
        val takenOver = placeholder?.let { clientDataSource.takeOverClient(businessId, it.id, profile) }
        if (takenOver == null) return clientDataSource.getOrCreateIntegratedClient(businessId, profile)

        announceTakeover(businessId, userId, takenOver)
        return takenOver
    }

    private suspend fun getProfile(userId: Uuid): Client.Integrated {
        val user = userClient.getUserById(userId).getOrThrow()
        return Client.Integrated(
            id = Uuid.random(),
            name = user.name,
            lastName = user.lastName,
            phone = user.phone,
            email = user.email,
            userId = userId,
            telegramUsername = user.telegramUsername,
        )
    }

    private suspend fun findPlaceholder(businessId: Uuid, email: String?): Client.Detached? {
        if (email == null) return null

        return clientDataSource.getClientsByEmails(businessId, listOf(email))
            .filterIsInstance<Client.Detached>()
            .firstOrNull()
    }

    private suspend fun announceTakeover(businessId: Uuid, userId: Uuid, takenOver: Client) {
        val link = BusinessEvent.ClientLinked(
            businessId,
            clientId = takenOver.id,
            userId = userId,
            details = ClientDetails.of(takenOver),
            mergedClientIds = emptyList(),
        )
        eventProducer.send(link)
    }

    private suspend fun getServices(businessId: Uuid, serviceIds: List<Uuid>): List<Service> {
        return serviceDataSource.getServicesExpanded(businessId, serviceIds) ?: throw Error.ServiceNotFound()
    }
}
