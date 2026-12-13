package com.bookk.business.microservice.route.api.model

import com.bookk.business.domain.api.service.entity.Service
import com.bookk.business.domain.api.service.entity.ServiceGroup
import com.bookk.library.serializer.MoneySerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.joda.money.Money
import kotlin.time.Duration
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
internal class ServiceRequest(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val businessId: Uuid,
    @ProtoNumber(3) val group: ServiceGroup,
    @ProtoNumber(4) val name: String,
    @ProtoNumber(5) val duration: Duration,
    @ProtoNumber(6)
    @Serializable(with = MoneySerializer::class)
    val price: Money,
    @ProtoNumber(7) val isAvailable: Boolean,
    @ProtoNumber(8) val createdAt: Instant,
    @ProtoNumber(9) val employees: ServiceEmployees?,
) {
    fun service(): Service {
        return Service(
            id = id,
            businessId = businessId,
            group = group,
            name = name,
            duration = duration,
            price = price,
            isAvailable = isAvailable,
            createdAt = createdAt,
        )
    }

    companion object {
        fun of(service: Service, employees: ServiceEmployees?): ServiceRequest {
            return ServiceRequest(
                id = service.id,
                businessId = service.businessId,
                group = service.group,
                name = service.name,
                duration = service.duration,
                price = service.price,
                isAvailable = service.isAvailable,
                createdAt = service.createdAt,
                employees = employees,
            )
        }
    }
}
