package com.bookk.appointments.data.orm.entity

import com.bookk.appointments.data.orm.table.PriceAdjustmentServicesTable
import com.bookk.appointments.domain.api.entity.AdditionalService
import com.bookk.appointments.domain.api.entity.ServiceSnapshot
import com.bookk.core.data.DecoratorUuidEntityClass
import com.bookk.library.money.moneyOfUnscaled
import com.bookk.library.money.unscaled
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.UuidEntity
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

internal class PriceAdjustmentServiceEntity(id: EntityID<Uuid>) : UuidEntity(id) {

    var priceAdjustmentId by PriceAdjustmentServicesTable.priceAdjustmentId
    var serviceId by PriceAdjustmentServicesTable.serviceId
    var serviceName by PriceAdjustmentServicesTable.serviceName
    var serviceGroupId by PriceAdjustmentServicesTable.serviceGroupId
    var serviceGroupName by PriceAdjustmentServicesTable.serviceGroupName
    var priceCurrency by PriceAdjustmentServicesTable.priceCurrency
    var priceUnscaled by PriceAdjustmentServicesTable.priceUnscaled
    var priceScale by PriceAdjustmentServicesTable.priceScale
    var durationMinutes by PriceAdjustmentServicesTable.durationMinutes
    var count by PriceAdjustmentServicesTable.count

    fun domain(): AdditionalService {
        val service = ServiceSnapshot(
            id = serviceId,
            name = serviceName,
            groupId = serviceGroupId,
            groupName = serviceGroupName,
            price = moneyOfUnscaled(priceCurrency, priceUnscaled, priceScale),
            duration = durationMinutes.minutes,
        )
        return AdditionalService(service = service, count = count)
    }

    companion object : DecoratorUuidEntityClass<PriceAdjustmentServiceEntity>(PriceAdjustmentServicesTable) {
        fun new(ownerId: EntityID<Uuid>, additional: AdditionalService): PriceAdjustmentServiceEntity = new {
            val service = additional.service
            priceAdjustmentId = ownerId
            serviceId = service.id
            serviceName = service.name
            serviceGroupId = service.groupId
            serviceGroupName = service.groupName
            priceCurrency = service.price.currencyUnit.code
            priceUnscaled = service.price.unscaled()
            priceScale = service.price.amount.scale()
            durationMinutes = service.duration.inWholeMinutes
            count = additional.count
        }
    }
}
