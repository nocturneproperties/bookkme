package com.bookk.server.auth.client

import com.bookk.core.data.eventstreaming.EventStreaming
import com.bookk.core.domain.entity.DemoBusinessKind
import com.bookk.core.domain.entity.Language
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface AuthEvent : EventStreaming.Event<String> {
    @Serializable
    data class AccountDormancyWarning(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val deletesAt: Instant,
        @ProtoNumber(3) val final: Boolean,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.account_dormancy_warning"
        }
    }

    @Serializable
    data class AccountDeletionScheduled(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val deletesAt: Instant,
        @ProtoNumber(3) val reminder: Boolean,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.account_deletion_scheduled"
        }
    }

    @Serializable
    data class TelegramActionConfirmed(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val challengeId: String,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.telegram_action_confirmed"
        }
    }

    @Serializable
    data class AccountDeletionCancelled(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(4) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.account_deletion_cancelled"
        }
    }

    @Serializable
    data class AccountRecovered(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(4) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.account_recovered"
        }
    }

    @Serializable
    data class AccountRecoveryOpened(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val allowedUntil: Instant,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.account_recovery_opened"
        }
    }

    @Serializable
    data class DemoAccountCreated(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val expiresAt: Instant,
        @ProtoNumber(3) val timeZoneId: String,
        @ProtoNumber(4) val language: Language,
        @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(7) val businessKind: DemoBusinessKind = DemoBusinessKind.GENERAL,
        @ProtoNumber(8) val startedAt: Instant = expiresAt - LENGTH_WHEN_START_IS_MISSING,
        @ProtoNumber(9) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(6)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.demo_account_created"
            private val LENGTH_WHEN_START_IS_MISSING = 14.days
        }
    }

    @Serializable
    data class DemoUpgraded(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(4) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC
        override val partitionKey: String get() = userId.toString()

        companion object {
            const val TOPIC = "auth.demo_upgraded"
        }
    }

    @Serializable
    data class UserDeleted(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(4) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "auth.user_deleted"
        }
    }

    @Serializable
    data class DeviceCreated(
        @ProtoNumber(1) val authId: Uuid,
        @ProtoNumber(2) val userId: Uuid,
        @ProtoNumber(3) val deviceUuid: Uuid,
        @ProtoNumber(4) val language: Language,
        @ProtoNumber(5) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(7) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(6)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "auth.device_created"
        }
    }

    @Serializable
    data class DeviceLanguageUpdated(
        @ProtoNumber(1) val deviceUuid: Uuid,
        @ProtoNumber(2) val language: Language,
        @ProtoNumber(5) val authId: Uuid = Uuid.NIL,
        @ProtoNumber(3) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(6) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(4)
        override val topic: String = TOPIC
        override val partitionKey: String get() = deviceUuid.toString()

        companion object {
            const val TOPIC = "auth.device_language_updated"
        }
    }

    @Serializable
    data class DeviceDeleted(
        @ProtoNumber(1) val deviceUuid: Uuid,
        @ProtoNumber(4) val authId: Uuid = Uuid.NIL,
        @ProtoNumber(2) override val idempotencyKey: String = Uuid.random().toString(),
        @ProtoNumber(5) override val occurredAt: Instant = Clock.System.now(),
    ) : AuthEvent {
        @ProtoNumber(3)
        override val topic: String = TOPIC

        companion object {
            const val TOPIC = "auth.device_deleted"
        }
    }

    @Serializable
    data class DeviceSignedOut(
        @ProtoNumber(1) val authId: Uuid,
        @ProtoNumber(2) val deviceUuid: Uuid,
        @ProtoNumber(3) val signedOutAt: Instant,
        @ProtoNumber(4) override val idempotencyKey: String = Uuid.random().toString(),
    ) : AuthEvent {
        @ProtoNumber(5)
        override val topic: String = TOPIC
        override val partitionKey: String get() = deviceUuid.toString()
        override val occurredAt: Instant get() = signedOutAt

        companion object {
            const val TOPIC = "auth.device_signed_out"
        }
    }
}
