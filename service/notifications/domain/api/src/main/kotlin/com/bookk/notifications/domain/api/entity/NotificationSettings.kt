package com.bookk.notifications.domain.api.entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.uuid.Uuid

@Serializable
data class NotificationSettings(
    @ProtoNumber(1) val id: Uuid,
    @ProtoNumber(2) val userId: Uuid,
    @ProtoNumber(4) val channels: List<NotificationChannelSettings>,
    @ProtoNumber(5) val personal: PersonalNotifications,
    @ProtoNumber(6) val business: BusinessNotifications,
) {

    constructor(userId: Uuid) : this(
        id = Uuid.random(),
        userId = userId,
        channels = listOf(
            NotificationChannelSettings(
                id = Uuid.random(),
                channel = CommunicationChannel.PUSH_NOTIFICATIONS,
                enabled = false,
                availableToClients = true,
            ),
            NotificationChannelSettings(
                id = Uuid.random(),
                channel = CommunicationChannel.EMAIL,
                enabled = false,
                availableToClients = true,
            ),
            NotificationChannelSettings(
                id = Uuid.random(),
                channel = CommunicationChannel.TELEGRAM,
                enabled = false,
                availableToClients = true,
            ),
        ),
        personal = PersonalNotifications.DEFAULT,
        business = BusinessNotifications.DEFAULT,
    )

    companion object {
        fun stub(
            id: Uuid = Uuid.random(),
            userId: Uuid = Uuid.random(),
            channels: List<NotificationChannelSettings> = emptyList(),
            personal: PersonalNotifications = PersonalNotifications.DEFAULT,
            business: BusinessNotifications = BusinessNotifications.DEFAULT,
        ): NotificationSettings {
            return NotificationSettings(
                id = id,
                userId = userId,
                channels = channels,
                personal = personal,
                business = business,
            )
        }
    }
}
