package com.bookk.business.data.orm.entity

import com.bookk.business.data.orm.table.ServiceGroupTable
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.core.data.DecoratorUuidEntityClass
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal class ServiceGroupEntity(id: EntityID<Uuid>) : UuidEntity(id) {

    val businessId by ServiceGroupTable.businessId
    var name by ServiceGroupTable.name
    val createdAt by ServiceGroupTable.createdAt
    var updatedAt by ServiceGroupTable.updatedAt

    fun toDomain(): ServiceGroup = ServiceGroup(
        id = id.value,
        businessId = businessId.value,
        name = name,
        createdAt = createdAt,
    )

    companion object : DecoratorUuidEntityClass<ServiceGroupEntity>(ServiceGroupTable) {
        fun findInBusinessAndRename(group: ServiceGroup): ServiceGroupEntity? {
            val inBusiness = (ServiceGroupTable.id eq group.id) and (ServiceGroupTable.businessId eq group.businessId)
            return find { inBusiness }.forUpdate().singleOrNull()?.apply {
                name = group.name
                updatedAt = Clock.System.now()
            }
        }
    }
}
