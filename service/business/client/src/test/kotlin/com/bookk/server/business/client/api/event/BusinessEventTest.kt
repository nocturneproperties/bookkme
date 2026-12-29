package com.bookk.server.business.client.api.event

import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.business.client.api.BusinessDTO
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
private data class LegacyEmployeePermissionsChanged(
    val employeeUserId: Uuid,
    val businessId: Uuid,
    val permissions: BusinessPermissions,
    val idempotencyKey: String,
) {
    val topic: String = BusinessEvent.EmployeePermissionsChanged.TOPIC
}

@Serializable
private data class PinnedEmployeeInvitationRedeemed(
    @ProtoNumber(1) val inviterUserId: Uuid,
    @ProtoNumber(2) val employeeUserId: Uuid,
    @ProtoNumber(3) val employeeName: String,
    @ProtoNumber(4) val businessId: Uuid,
    @ProtoNumber(5) val businessName: String,
    @ProtoNumber(6) val idempotencyKey: String,
    @ProtoNumber(7) val topic: String,
    @ProtoNumber(8) val employeeId: Uuid,
)

internal class BusinessEventTest {

    private val protoBuf = ProtoBuf { encodeDefaults = true }

    private val businessId = Uuid.random()

    @Test
    fun `should key the updated event by business id`() = runUnitTest {
        given()
        val event = BusinessEvent.Updated(BusinessDTO.stub(id = businessId), Instant.fromEpochMilliseconds(1000))

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(businessId.toString(), partitionKey)
    }

    @Test
    fun `should key the deleted event by business id`() = runUnitTest {
        given()
        val event = BusinessEvent.Deleted(businessId)

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(businessId.toString(), partitionKey)
    }

    @Test
    fun `should route consecutive updates of one business to the same partition key`() = runUnitTest {
        given()
        val first = BusinessEvent.Updated(BusinessDTO.stub(id = businessId), Instant.fromEpochMilliseconds(1000))
        val second = BusinessEvent.Updated(BusinessDTO.stub(id = businessId), Instant.fromEpochMilliseconds(2000))

        whenn()
        val keys = setOf(first.partitionKey, second.partitionKey)

        then()
        assertEquals(1, keys.size)
    }

    @Test
    fun `should route updates of different businesses to different partition keys`() = runUnitTest {
        given()
        val mine = BusinessEvent.Updated(BusinessDTO.stub(id = businessId), Instant.fromEpochMilliseconds(1000))
        val other = BusinessEvent.Updated(BusinessDTO.stub(), Instant.fromEpochMilliseconds(1000))

        whenn()
        val keys = setOf(mine.partitionKey, other.partitionKey)

        then()
        assertEquals(2, keys.size)
    }

    @Test
    fun `should keep the partition key out of the serialized form`() = runUnitTest {
        given()
        val descriptor = BusinessEvent.Updated.serializer().descriptor

        whenn()
        val serializedFields = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }

        then()
        assertFalse(serializedFields.contains("partitionKey"))
        assertEquals(listOf("business", "updatedAt", "idempotencyKey", "topic"), serializedFields)
    }

    @Test
    fun `should decode a permissions changed event from before the suspended flag and the time of change`() = runUnitTest {
        given()
        val legacy = LegacyEmployeePermissionsChanged(Uuid.random(), businessId, BusinessPermissions.VIEW_ONLY, "key")
        val bytes = protoBuf.encodeToByteArray(LegacyEmployeePermissionsChanged.serializer(), legacy)

        whenn()
        val decoded = protoBuf.decodeFromByteArray(BusinessEvent.EmployeePermissionsChanged.serializer(), bytes)

        then()
        assertEquals(
            BusinessEvent.EmployeePermissionsChanged(
                legacy.employeeUserId,
                businessId,
                BusinessPermissions.VIEW_ONLY,
                "key",
                suspended = false,
                occurredAt = decoded.occurredAt,
            ),
            decoded,
        )
        assertEquals(BusinessEvent.EmployeePermissionsChanged.TOPIC, decoded.topic)
    }

    @Test
    fun `should let a consumer without the suspended flag decode a new permissions changed event`() = runUnitTest {
        given()
        val event = BusinessEvent.EmployeePermissionsChanged(
            Uuid.random(),
            businessId,
            BusinessPermissions.NONE,
            "key",
            suspended = true,
            occurredAt = Instant.fromEpochSeconds(10, 123_456_789),
        )
        val bytes = protoBuf.encodeToByteArray(BusinessEvent.EmployeePermissionsChanged.serializer(), event)

        whenn()
        val decoded = protoBuf.decodeFromByteArray(LegacyEmployeePermissionsChanged.serializer(), bytes)

        then()
        assertEquals(
            LegacyEmployeePermissionsChanged(event.employeeUserId, businessId, BusinessPermissions.NONE, "key"),
            decoded,
        )
        assertEquals(BusinessEvent.EmployeePermissionsChanged.TOPIC, decoded.topic)
    }

    @Test
    fun `should round trip the suspended flag and the time of change`() = runUnitTest {
        given()
        val event = BusinessEvent.EmployeePermissionsChanged(
            Uuid.random(),
            businessId,
            BusinessPermissions.NONE,
            suspended = true,
            occurredAt = Instant.fromEpochSeconds(10, 123_456_789),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.EmployeePermissionsChanged.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.EmployeePermissionsChanged.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should key the client linked event by business id`() = runUnitTest {
        given()
        val event = BusinessEvent.ClientLinked(businessId, clientId = Uuid.random(), userId = Uuid.random(), null)

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(businessId.toString(), partitionKey)
    }

    @Test
    fun `should decode a client linked event from before the details as having no details`() = runUnitTest {
        given()
        val pinned = PinnedClientLinked(
            businessId,
            Uuid.random(),
            Uuid.random(),
            listOf(Uuid.random(), Uuid.random()),
            "key",
            BusinessEvent.ClientLinked.TOPIC,
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.ClientLinked.serializer(),
            protoBuf.encodeToByteArray(PinnedClientLinked.serializer(), pinned),
        )

        then()
        assertEquals(
            BusinessEvent.ClientLinked(
                businessId,
                pinned.clientId,
                pinned.userId,
                details = null,
                mergedClientIds = pinned.mergedClientIds,
                idempotencyKey = "key",
                occurredAt = decoded.occurredAt,
            ),
            decoded,
        )
        assertEquals(BusinessEvent.ClientLinked.TOPIC, decoded.topic)
    }

    @Test
    fun `should round trip a client linked event that merged nothing`() = runUnitTest {
        given()
        val event = BusinessEvent.ClientLinked(
            businessId,
            clientId = Uuid.random(),
            userId = Uuid.random(),
            details = null,
            mergedClientIds = emptyList(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.ClientLinked.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.ClientLinked.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should round trip an export ready event, keyed by the business`() = runUnitTest {
        given()
        val event = BusinessEvent.ExportReady(
            businessId,
            ownerUserId = Uuid.random(),
            expiresAt = Instant.fromEpochMilliseconds(5_000),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.ExportReady.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.ExportReady.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals(businessId.toString(), decoded.partitionKey)
        assertEquals(BusinessEvent.ExportReady.TOPIC, decoded.topic)
    }

    @Test
    fun `should carry the employee id in a redeemed invitation`() = runUnitTest {
        given()
        val event = BusinessEvent.EmployeeInvitationRedeemed(
            inviterUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeName = "Alice",
            businessId = businessId,
            businessName = "Barbershop",
            employeeId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.EmployeeInvitationRedeemed.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.EmployeeInvitationRedeemed.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should decode a redeemed invitation from its pinned field numbers`() = runUnitTest {
        given()
        val pinned = PinnedEmployeeInvitationRedeemed(
            inviterUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            employeeName = "Alice",
            businessId = businessId,
            businessName = "Barbershop",
            idempotencyKey = "key",
            topic = BusinessEvent.EmployeeInvitationRedeemed.TOPIC,
            employeeId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.EmployeeInvitationRedeemed.serializer(),
            protoBuf.encodeToByteArray(PinnedEmployeeInvitationRedeemed.serializer(), pinned),
        )

        then()
        val expected = BusinessEvent.EmployeeInvitationRedeemed(
            inviterUserId = pinned.inviterUserId,
            employeeUserId = pinned.employeeUserId,
            employeeName = pinned.employeeName,
            businessId = pinned.businessId,
            businessName = pinned.businessName,
            employeeId = pinned.employeeId,
            idempotencyKey = "key",
        )
        assertEquals(expected.copy(occurredAt = decoded.occurredAt), decoded)
    }

    @Test
    fun `should name the employee as the data subject of a redeemed invitation`() = runUnitTest {
        given()
        val employeeUserId = Uuid.random()
        val event = BusinessEvent.EmployeeInvitationRedeemed(
            inviterUserId = Uuid.random(),
            employeeUserId = employeeUserId,
            employeeName = "Alice",
            businessId = businessId,
            businessName = "Barbershop",
            employeeId = Uuid.random(),
        )

        whenn()
        val subject = event.dataSubject

        then()
        assertEquals(DataSubject.User(employeeUserId), subject)
    }

    @Test
    fun `should round trip a client linked event with the kept client's details`() = runUnitTest {
        given()
        val event = BusinessEvent.ClientLinked(
            businessId,
            clientId = Uuid.random(),
            userId = Uuid.random(),
            details = ClientDetails.stub(phone = null),
            mergedClientIds = listOf(Uuid.random()),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.ClientLinked.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.ClientLinked.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should name the linked client as the data subject of a client linked event`() = runUnitTest {
        given()
        val clientId = Uuid.random()
        val userId = Uuid.random()
        val event = BusinessEvent.ClientLinked(businessId, clientId, userId, ClientDetails.stub())

        whenn()
        val subject = event.dataSubject

        then()
        assertEquals(DataSubject.Client(clientId, userId), subject)
    }

    @Test
    fun `should round trip a client updated event, keyed by the business`() = runUnitTest {
        given()
        val event = BusinessEvent.ClientUpdated(
            businessId,
            clientId = Uuid.random(),
            userId = null,
            details = ClientDetails.stub(email = null),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            BusinessEvent.ClientUpdated.serializer(),
            protoBuf.encodeToByteArray(BusinessEvent.ClientUpdated.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals(BusinessEvent.ClientUpdated.TOPIC, decoded.topic)
        assertEquals(businessId.toString(), decoded.partitionKey)
    }

    @Test
    fun `should name the updated client as the data subject of a client updated event`() = runUnitTest {
        given()
        val clientId = Uuid.random()
        val event = BusinessEvent.ClientUpdated(businessId, clientId, userId = null, ClientDetails.stub())

        whenn()
        val subject = event.dataSubject

        then()
        assertEquals(DataSubject.Client(clientId, null), subject)
    }

    @Test
    fun `should round trip a seeded demo business keyed by its business`() = runUnitTest {
        given()
        val event = BusinessEvent.DemoBusinessSeeded(
            businessId = businessId,
            ownerUserId = Uuid.random(),
            employeeId = Uuid.random(),
            serviceIds = listOf(Uuid.random(), Uuid.random()),
            clientIds = listOf(Uuid.random()),
        )

        whenn()
        val bytes = protoBuf.encodeToByteArray(BusinessEvent.DemoBusinessSeeded.serializer(), event)
        val decoded = protoBuf.decodeFromByteArray(BusinessEvent.DemoBusinessSeeded.serializer(), bytes)

        then()
        assertEquals(event, decoded)
        assertEquals(BusinessEvent.DemoBusinessSeeded.TOPIC, decoded.topic)
        assertEquals(businessId.toString(), event.partitionKey)
    }

    @Test
    fun `should date a business update by its time of change without sending it twice`() = runUnitTest {
        given()
        val updatedAt = Instant.fromEpochMilliseconds(1000)
        val event = BusinessEvent.Updated(BusinessDTO.stub(id = businessId), updatedAt)
        val descriptor = BusinessEvent.Updated.serializer().descriptor

        whenn()
        val serializedFields = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }

        then()
        assertEquals(updatedAt, event.occurredAt)
        assertFalse(serializedFields.contains("occurredAt"))
    }
}

@Serializable
private data class PinnedClientLinked(
    @ProtoNumber(1) val businessId: Uuid,
    @ProtoNumber(2) val clientId: Uuid,
    @ProtoNumber(3) val userId: Uuid,
    @ProtoNumber(4) val mergedClientIds: List<Uuid>,
    @ProtoNumber(5) val idempotencyKey: String,
    @ProtoNumber(6) val topic: String,
)
