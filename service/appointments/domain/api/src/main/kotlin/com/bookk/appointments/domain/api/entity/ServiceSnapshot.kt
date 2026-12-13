package com.bookk.appointments.domain.api.entity

import com.bookk.library.serializer.MoneySerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.joda.money.Money
import kotlin.time.Duration
import kotlin.uuid.Uuid

@Serializable
data class ServiceSnapshot(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val name: String,
    @ProtoNumber(3) val groupId: Uuid,
    @ProtoNumber(6) val groupName: String,
    @ProtoNumber(4)
    @Serializable(with = MoneySerializer::class)
    val price: Money,
    @ProtoNumber(5) val duration: Duration,
) {
    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            name: String = "Service Name",
            groupName: String = "Group Name",
            price: Money = Money.parse("USD 100"),
            duration: Duration = Duration.parse("30m"),
        ): ServiceSnapshot {
            return ServiceSnapshot(
                id = id,
                name = name,
                groupId = Uuid.random(),
                groupName = groupName,
                price = price,
                duration = duration,
            )
        }
    }
}
