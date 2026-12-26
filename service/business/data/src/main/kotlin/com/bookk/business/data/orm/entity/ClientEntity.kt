package com.bookk.business.data.orm.entity

import com.bookk.business.data.orm.table.ClientNameTokenTable
import com.bookk.business.data.orm.table.ClientTable
import com.bookk.business.domain.api.client.entity.Client
import com.bookk.core.data.DecoratorUuidEntityClass
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class ClientEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    val businessId by ClientTable.businessId
    var userId by ClientTable.userId
    var nameEncrypted by ClientTable.nameEncrypted
    var lastNameEncrypted by ClientTable.lastNameEncrypted
    var phoneEncrypted by ClientTable.phoneEncrypted
    var emailEncrypted by ClientTable.emailEncrypted
    var descriptionEncrypted by ClientTable.descriptionEncrypted
    var telegramUsernameEncrypted by ClientTable.telegramUsernameEncrypted
    var emailIndex by ClientTable.emailIndex
    var phoneIndex by ClientTable.phoneIndex
    val createdAt by ClientTable.createdAt
    var sourceUpdatedAt by ClientTable.sourceUpdatedAt
    var lastActivityAt by ClientTable.lastActivityAt
    var detailsUpdatedAt by ClientTable.detailsUpdatedAt
    var suspendedAt by ClientTable.suspendedAt

    fun storedContact(): StoredContact {
        val encrypted = EncryptedContact(
            name = nameEncrypted,
            lastName = lastNameEncrypted,
            phone = phoneEncrypted,
            email = emailEncrypted,
            description = descriptionEncrypted,
            telegramUsername = telegramUsernameEncrypted,
        )
        return StoredContact(subjectId = id.value, encrypted = encrypted)
    }

    fun toDomain(contact: Contact): Client {
        return when (val userId = userId) {
            null -> Client.Detached(
                id = id.value,
                name = contact.name,
                lastName = contact.lastName,
                phone = contact.phone,
                email = contact.email,
                description = contact.description,
                createdAt = createdAt,
                telegramUsername = contact.telegramUsername,
                detailsUpdatedAt = detailsUpdatedAt,
                suspendedAt = suspendedAt,
            )

            else -> Client.Integrated(
                id = id.value,
                name = contact.name,
                lastName = contact.lastName,
                phone = contact.phone,
                email = contact.email,
                userId = userId,
                description = contact.description,
                createdAt = createdAt,
                telegramUsername = contact.telegramUsername,
                detailsUpdatedAt = detailsUpdatedAt,
                suspendedAt = suspendedAt,
            )
        }
    }

    companion object : DecoratorUuidEntityClass<ClientEntity>(ClientTable) {
        fun UpdateBuilder<*>.writeContact(
            contact: EncryptedContact,
            indexes: ContactIndexes,
            detailsUpdatedAt: Instant,
        ) {
            this[ClientTable.nameEncrypted] = contact.name
            this[ClientTable.lastNameEncrypted] = contact.lastName
            this[ClientTable.phoneEncrypted] = contact.phone
            this[ClientTable.emailEncrypted] = contact.email
            this[ClientTable.descriptionEncrypted] = contact.description
            this[ClientTable.telegramUsernameEncrypted] = contact.telegramUsername
            this[ClientTable.emailIndex] = indexes.email
            this[ClientTable.phoneIndex] = indexes.phone
            this[ClientTable.detailsUpdatedAt] = detailsUpdatedAt
        }

        fun ClientEntity.storeContact(
            contact: EncryptedContact,
            indexes: ContactIndexes,
            reindex: ContactReindex,
            detailsUpdatedAt: Instant?,
        ) {
            nameEncrypted = contact.name
            lastNameEncrypted = contact.lastName
            phoneEncrypted = contact.phone
            emailEncrypted = contact.email
            descriptionEncrypted = contact.description
            telegramUsernameEncrypted = contact.telegramUsername
            if (reindex.email) emailIndex = indexes.email
            if (reindex.phone) phoneIndex = indexes.phone
            if (reindex.name) replaceNameTokens(indexes.nameTokens)
            if (detailsUpdatedAt != null) this.detailsUpdatedAt = detailsUpdatedAt
        }

        fun insertNameTokens(businessId: Uuid, tokensByClient: Map<Uuid, List<ByteArray>>) {
            val rows = tokensByClient.flatMap { (clientId, tokens) -> tokens.map { clientId to it } }
            ClientNameTokenTable.batchInsert(rows, shouldReturnGeneratedValues = false) { (clientId, token) ->
                this[ClientNameTokenTable.businessId] = businessId
                this[ClientNameTokenTable.token] = token
                this[ClientNameTokenTable.clientId] = clientId
            }
        }

        private fun ClientEntity.replaceNameTokens(tokens: List<ByteArray>) {
            val clientId = id.value
            ClientNameTokenTable.deleteWhere { ClientNameTokenTable.clientId eq clientId }
            insertNameTokens(businessId.value, mapOf(clientId to tokens))
        }
    }
}
