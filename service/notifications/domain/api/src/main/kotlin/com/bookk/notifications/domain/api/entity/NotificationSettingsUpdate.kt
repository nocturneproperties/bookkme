package com.bookk.notifications.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class NotificationSettingsUpdate(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(3) val channels: List<NotificationChannelSettings>,
    @ProtoNumber(4) val personal: PersonalNotifications,
    @ProtoNumber(5) val business: BusinessNotifications,
)
