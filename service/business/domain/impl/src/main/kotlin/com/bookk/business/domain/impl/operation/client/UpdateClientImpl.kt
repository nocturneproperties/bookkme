package com.bookk.business.domain.impl.operation.client

import com.bookk.business.domain.api.business.entity.BusinessResource
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.business.domain.api.client.entity.toRemote
import com.bookk.business.domain.api.client.operation.UpdateClient
import com.bookk.business.domain.datasource.BusinessPermissionDataSource
import com.bookk.business.domain.datasource.ClientDataSource
import com.bookk.core.data.eventstreaming.StandardEventProducer
import com.bookk.core.data.eventstreaming.send
import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.domain.entity.onConstraintFailure
import com.bookk.server.business.client.api.event.BusinessEvent
import com.bookk.server.business.client.api.event.ClientDetails
import library.permissions.PermissionAction
import library.permissions.assert
import library.validation.EmailValidator
import library.validation.NameValidator
import library.validation.PhoneValidator
import kotlin.uuid.Uuid

internal class UpdateClientImpl(
    private val transactionManager: TransactionManager,
    private val clientDataSource: ClientDataSource,
    private val businessPermissionDataSource: BusinessPermissionDataSource,
    private val eventProducer: StandardEventProducer,
) : UpdateClient {
    override suspend fun invoke(
        requestUserId: Uuid,
        businessId: Uuid,
        model: ClientUpdateModel,
    ): Result<ClientRemote> {
        val validated = runCatching { model.validated() }.getOrElse { return Result.failure(it) }

        return transactionManager.transaction {
            val locked = clientDataSource.getClientForUpdate(businessId, validated.id)
            assertCanUpdateClients(requestUserId, businessId)
            val existing = locked ?: throw UpdateClient.Error.NotFound()
            requirePersonalInfoEditable(existing, validated)

            val updated = clientDataSource.updateClient(businessId, validated) ?: throw UpdateClient.Error.NotFound()
            announceDetailsChange(businessId, existing, updated)
            updated.toRemote()
        }.onConstraintFailure { throw UpdateClient.Error.ClientExist() }
    }

    private fun ClientUpdateModel.validated(): ClientUpdateModel {
        val name = name?.also { name ->
            if (!NameValidator.isValid(name, minLength = 0, maxLength = MAX_CLIENT_NAME_LENGTH)) {
                throw UpdateClient.Error.ClientValidationError()
            }
        }
        val lastName = lastName?.also { lastName ->
            if (!NameValidator.isValid(lastName, minLength = 0, maxLength = MAX_CLIENT_NAME_LENGTH)) {
                throw UpdateClient.Error.ClientValidationError()
            }
        }
        val phone = phone?.takeIf { it.isNotBlank() }?.also { phone ->
            if (!PhoneValidator.isValid(phone)) throw UpdateClient.Error.ClientValidationError()
        }
        val email = email?.takeIf { it.isNotBlank() }?.also { email ->
            if (!EmailValidator.isValid(email)) throw UpdateClient.Error.ClientValidationError()
        }
        val telegramUsername = telegramUsername?.let { username ->
            if (username.isBlank()) {
                CLEARED_TELEGRAM_USERNAME
            } else {
                username.toTelegramUsername() ?: throw UpdateClient.Error.TelegramUsernameInvalid()
            }
        }
        return copy(
            name = name?.trim(),
            lastName = lastName?.trim(),
            phone = phone?.trim(),
            email = email?.trim(),
            description = description?.trim()?.take(Client.MAX_DESCRIPTION_LENGTH),
            telegramUsername = telegramUsername,
        )
    }

    private suspend fun assertCanUpdateClients(requestUserId: Uuid, businessId: Uuid) {
        businessPermissionDataSource.getPermission(requestUserId, businessId, BusinessResource.CLIENTS)
            .assert(PermissionAction.UPDATE)
    }

    private fun requirePersonalInfoEditable(existing: Client, model: ClientUpdateModel) {
        if (existing is Client.Integrated && model.changesPersonalInfoOf(existing)) {
            throw UpdateClient.Error.PersonalInfoNotEditable()
        }
    }

    private fun ClientUpdateModel.changesPersonalInfoOf(existing: Client): Boolean {
        val isNameChange = name != null && name != existing.name
        val isLastNameChange = lastName != null && lastName != existing.lastName
        val isPhoneChange = phone != null && phone != existing.phone
        val isEmailChange = email != null && email != existing.email
        val requestedTelegramUsername = telegramUsername?.ifEmpty { null }
        val isTelegramUsernameChange =
            telegramUsername != null && requestedTelegramUsername != existing.telegramUsername
        return isNameChange || isLastNameChange || isPhoneChange || isEmailChange || isTelegramUsernameChange
    }

    private suspend fun announceDetailsChange(businessId: Uuid, existing: Client, updated: Client) {
        if (updated.detailsUpdatedAt == existing.detailsUpdatedAt) return
        val details = ClientDetails.of(updated) ?: return

        val userId = (updated as? Client.Integrated)?.userId
        eventProducer.send(BusinessEvent.ClientUpdated(businessId, updated.id, userId, details))
    }

    private companion object {
        const val CLEARED_TELEGRAM_USERNAME = ""
    }
}
