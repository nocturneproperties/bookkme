package com.bookk.server.auth.client

import com.bookk.core.domain.entity.DemoBusinessKind
import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AuthEventTest {

    private val deviceUuid = Uuid.random()

    private fun languageUpdated(
        device: Uuid = deviceUuid,
        language: Language = Language.EN,
    ) = AuthEvent.DeviceLanguageUpdated(deviceUuid = device, language = language, authId = Uuid.random())

    @Test
    fun `should key the device language updated event by device id`() = runUnitTest {
        given()
        val event = languageUpdated()

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(deviceUuid.toString(), partitionKey)
    }

    @Test
    fun `should route consecutive language updates of one device to the same partition key`() = runUnitTest {
        given()
        val first = languageUpdated()
        val second = languageUpdated()

        whenn()
        val keys = setOf(first.partitionKey, second.partitionKey)

        then()
        assertEquals(1, keys.size)
    }

    @Test
    fun `should route language updates of different devices to different partition keys`() = runUnitTest {
        given()
        val mine = languageUpdated()
        val other = languageUpdated(device = Uuid.random())

        whenn()
        val keys = setOf(mine.partitionKey, other.partitionKey)

        then()
        assertEquals(2, keys.size)
    }

    @Test
    fun `should keep the partition key out of the serialized form`() = runUnitTest {
        given()
        val descriptor = AuthEvent.DeviceLanguageUpdated.serializer().descriptor

        whenn()
        val serializedFields = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }

        then()
        assertFalse(serializedFields.contains("partitionKey"))
    }

    @Test
    fun `should key the account recovered event by user id and keep it on the wire`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecovered(userId = Uuid.random())

        whenn()
        val bytes = ProtoBuf.encodeToByteArray(AuthEvent.AccountRecovered.serializer(), event)
        val decoded = ProtoBuf.decodeFromByteArray(AuthEvent.AccountRecovered.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(event.userId.toString(), event.partitionKey)
    }

    @Test
    fun `should key the account recovery opened event by user id and keep it on the wire`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecoveryOpened(Uuid.random(), Instant.parse("2027-01-02T10:00:00Z"))

        whenn()
        val bytes = ProtoBuf.encodeToByteArray(AuthEvent.AccountRecoveryOpened.serializer(), event)
        val decoded = ProtoBuf.decodeFromByteArray(AuthEvent.AccountRecoveryOpened.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(event.userId.toString(), event.partitionKey)
    }

    @Serializable
    private data class LegacyDeviceDeleted(
        @ProtoNumber(1) val deviceUuid: Uuid,
        @ProtoNumber(2) val idempotencyKey: String,
        @ProtoNumber(3) val topic: String = AuthEvent.DeviceDeleted.TOPIC,
    )

    @Serializable
    private data class LegacyDeviceLanguageUpdated(
        @ProtoNumber(1) val deviceUuid: Uuid,
        @ProtoNumber(2) val language: Language,
        @ProtoNumber(3) val idempotencyKey: String,
        @ProtoNumber(4) val topic: String = AuthEvent.DeviceLanguageUpdated.TOPIC,
    )

    @Test
    fun `should preserve existing wire fields and carry the account on device events`() = runUnitTest {
        given()
        val authId = Uuid.random()
        val uuid = Uuid.random()
        val deleted = AuthEvent.DeviceDeleted(uuid, authId = authId)
        val updated = AuthEvent.DeviceLanguageUpdated(uuid, Language.UK, authId = authId)
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val deletionBytes = protoBuf.encodeToByteArray(AuthEvent.DeviceDeleted.serializer(), deleted)
        val updateBytes = protoBuf.encodeToByteArray(AuthEvent.DeviceLanguageUpdated.serializer(), updated)
        val legacyDeleted = protoBuf.decodeFromByteArray(LegacyDeviceDeleted.serializer(), deletionBytes)
        val legacyUpdated = protoBuf.decodeFromByteArray(LegacyDeviceLanguageUpdated.serializer(), updateBytes)

        then()
        assertEquals(LegacyDeviceDeleted(uuid, deleted.idempotencyKey), legacyDeleted)
        assertEquals(LegacyDeviceLanguageUpdated(uuid, Language.UK, updated.idempotencyKey), legacyUpdated)
        assertEquals(deleted, protoBuf.decodeFromByteArray(AuthEvent.DeviceDeleted.serializer(), deletionBytes))
        assertEquals(updated, protoBuf.decodeFromByteArray(AuthEvent.DeviceLanguageUpdated.serializer(), updateBytes))
    }

    @Test
    fun `should decode legacy device events with a missing account that the handler can reject`() = runUnitTest {
        given()
        val uuid = Uuid.random()
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val deletionBytes = protoBuf.encodeToByteArray(
            LegacyDeviceDeleted.serializer(),
            LegacyDeviceDeleted(uuid, "old-delete"),
        )
        val updateBytes = protoBuf.encodeToByteArray(
            LegacyDeviceLanguageUpdated.serializer(),
            LegacyDeviceLanguageUpdated(uuid, Language.UK, "old-update"),
        )

        whenn()
        val deleted = protoBuf.decodeFromByteArray(AuthEvent.DeviceDeleted.serializer(), deletionBytes)
        val updated = protoBuf.decodeFromByteArray(AuthEvent.DeviceLanguageUpdated.serializer(), updateBytes)

        then()
        assertEquals(uuid, deleted.deviceUuid)
        assertEquals("old-delete", deleted.idempotencyKey)
        assertEquals(Uuid.NIL, deleted.authId)
        assertEquals(uuid, updated.deviceUuid)
        assertEquals("old-update", updated.idempotencyKey)
        assertEquals(Language.UK, updated.language)
        assertEquals(Uuid.NIL, updated.authId)
    }

    @Test
    fun `should round trip a device sign out keyed by its device`() = runUnitTest {
        given()
        val event = AuthEvent.DeviceSignedOut(
            authId = Uuid.random(),
            deviceUuid = deviceUuid,
            signedOutAt = Instant.fromEpochMilliseconds(1_700_000_000_123),
        )
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val bytes = protoBuf.encodeToByteArray(AuthEvent.DeviceSignedOut.serializer(), event)
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DeviceSignedOut.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(AuthEvent.DeviceSignedOut.TOPIC, decoded.topic)
        assertEquals(deviceUuid.toString(), event.partitionKey)
    }

    @Test
    fun `should round trip a demo account creation keyed by its user`() = runUnitTest {
        given()
        val userId = Uuid.random()
        val event = AuthEvent.DemoAccountCreated(
            userId = userId,
            expiresAt = Instant.fromEpochMilliseconds(1_700_000_000_123),
            timeZoneId = "Europe/Warsaw",
            language = Language.PL,
            businessKind = DemoBusinessKind.HEALTH,
            startedAt = Instant.fromEpochMilliseconds(1_699_000_000_123),
        )
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val bytes = protoBuf.encodeToByteArray(AuthEvent.DemoAccountCreated.serializer(), event)
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DemoAccountCreated.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(AuthEvent.DemoAccountCreated.TOPIC, decoded.topic)
        assertEquals(userId.toString(), event.partitionKey)
    }

    @Test
    fun `should start a demo announced without its start 14 days before its end`() = runUnitTest {
        given()
        val expiresAt = Instant.fromEpochMilliseconds(1_700_000_000_123)
        val older = DemoAccountCreatedWithoutStart(Uuid.random(), expiresAt, "UTC", Language.EN, "key")
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val bytes = protoBuf.encodeToByteArray(DemoAccountCreatedWithoutStart.serializer(), older)
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DemoAccountCreated.serializer(), bytes)

        then()
        assertEquals(expiresAt - 14.days, decoded.startedAt)
    }

    @Test
    fun `should round trip a demo upgrade keyed by its user`() = runUnitTest {
        given()
        val userId = Uuid.random()
        val event = AuthEvent.DemoUpgraded(userId = userId)
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val bytes = protoBuf.encodeToByteArray(AuthEvent.DemoUpgraded.serializer(), event)
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DemoUpgraded.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(AuthEvent.DemoUpgraded.TOPIC, decoded.topic)
        assertEquals(userId.toString(), event.partitionKey)
    }

    @Serializable
    private class DemoAccountCreatedWithoutStart(
        @ProtoNumber(1) val userId: Uuid,
        @ProtoNumber(2) val expiresAt: Instant,
        @ProtoNumber(3) val timeZoneId: String,
        @ProtoNumber(4) val language: Language,
        @ProtoNumber(5) val idempotencyKey: String,
    )

    @Test
    fun `should carry the time a device event happened`() = runUnitTest {
        given()
        val occurredAt = Instant.fromEpochSeconds(10, 123_456_789)
        val created = AuthEvent.DeviceCreated(Uuid.random(), Uuid.random(), deviceUuid, Language.UK, "key", occurredAt)
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val bytes = protoBuf.encodeToByteArray(AuthEvent.DeviceCreated.serializer(), created)
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DeviceCreated.serializer(), bytes)

        then()
        assertEquals(occurredAt, decoded.occurredAt)
        assertEquals(created, decoded)
    }

    @Test
    fun `should date an event sent before events carried a time by when it is read`() = runUnitTest {
        given()
        val protoBuf = ProtoBuf { encodeDefaults = true }
        val older = LegacyDeviceLanguageUpdated(deviceUuid, Language.UK, "old-update")
        val bytes = protoBuf.encodeToByteArray(LegacyDeviceLanguageUpdated.serializer(), older)
        val readFrom = Clock.System.now()

        whenn()
        val decoded = protoBuf.decodeFromByteArray(AuthEvent.DeviceLanguageUpdated.serializer(), bytes)

        then()
        assertTrue(decoded.occurredAt in readFrom..Clock.System.now())
    }

    @Test
    fun `should date a sign out by the time the device signed out`() = runUnitTest {
        given()
        val signedOutAt = Instant.fromEpochMilliseconds(1_700_000_000_123)

        whenn()
        val event = AuthEvent.DeviceSignedOut(Uuid.random(), deviceUuid, signedOutAt)

        then()
        assertEquals(signedOutAt, event.occurredAt)
    }
}
