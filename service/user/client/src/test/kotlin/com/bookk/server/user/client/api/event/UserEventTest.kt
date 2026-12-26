package com.bookk.server.user.client.api.event

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentChanges
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class UserEventTest {

    private val userId = Uuid.random()

    private fun updated(id: Uuid = userId, name: String = "Name"): UserEvent.Updated {
        return UserEvent.Updated(
            userId = id,
            name = name,
            lastName = "Last name",
            email = "user@example.com",
            phone = null,
            updatedAt = Instant.fromEpochMilliseconds(1000),
            telegramUserId = null,
            telegramUsername = null,
        )
    }

    @Test
    fun `should key the updated event by user id`() = runUnitTest {
        given()
        val event = updated()

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(userId.toString(), partitionKey)
    }

    @Test
    fun `should route consecutive updates of one user to the same partition key`() = runUnitTest {
        given()
        val first = updated(name = "First")
        val second = updated(name = "Second")

        whenn()
        val keys = setOf(first.partitionKey, second.partitionKey)

        then()
        assertEquals(1, keys.size)
    }

    @Test
    fun `should route updates of different users to different partition keys`() = runUnitTest {
        given()
        val mine = updated()
        val other = updated(id = Uuid.random())

        whenn()
        val keys = setOf(mine.partitionKey, other.partitionKey)

        then()
        assertEquals(2, keys.size)
    }

    @Test
    fun `should keep the partition key out of the serialized form`() = runUnitTest {
        given()
        val descriptor = UserEvent.Updated.serializer().descriptor

        whenn()
        val serializedFields = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }

        then()
        assertFalse(serializedFields.contains("partitionKey"))
    }

    @Test
    fun `should key the data export ready event by user id`() = runUnitTest {
        given()
        val event = UserEvent.DataExportReady(userId = userId, expiresAt = Instant.fromEpochMilliseconds(1000))

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(userId.toString(), partitionKey)
        assertEquals(UserEvent.DataExportReady.TOPIC, event.topic)
    }

    @Test
    fun `should name the user as the data subject of the updated event`() = runUnitTest {
        given()
        val event = updated()

        whenn()
        val subject = event.dataSubject

        then()
        assertEquals(DataSubject.User(userId), subject)
    }

    @Test
    fun `should key the announced legal document event by user id`() = runUnitTest {
        given()
        val event = UserEvent.LegalDocumentAnnounced(
            userId = userId,
            document = LegalDocument.PRIVACY_POLICY,
            version = "2027-03-01",
            url = "https://bookkme.com/privacy/2027-03-01",
            effectiveAt = Instant.fromEpochMilliseconds(1000),
            changes = LegalDocumentChanges.stub(),
        )

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(userId.toString(), partitionKey)
        assertEquals(UserEvent.LegalDocumentAnnounced.TOPIC, event.topic)
    }
}
