package com.bookk.appointments.domain.api.entity

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.time.Instant

internal class RequestClientSnapshotTest {

    @Test
    fun `should keep every field, the erased mark included, as a client snapshot`() = runUnitTest {
        given()
        val requestClient = RequestClientSnapshot.stub().copy(
            fullName = "",
            phone = null,
            email = null,
            erased = true,
            detailsUpdatedAt = Instant.fromEpochMilliseconds(5),
        )

        whenn()
        val client = requestClient.toClientSnapshot()

        then()
        assertEquals(
            ClientSnapshot(
                id = requestClient.id,
                fullName = "",
                phone = null,
                email = null,
                userId = requestClient.userId,
                erased = true,
                detailsUpdatedAt = Instant.fromEpochMilliseconds(5),
            ),
            client,
        )
    }

    @Test
    fun `should never send when the client's details last changed`() = runUnitTest {
        given()
        val client = ClientSnapshot.stub().copy(detailsUpdatedAt = Instant.fromEpochMilliseconds(5))
        val protoBuf = ProtoBuf { encodeDefaults = true }

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            ClientSnapshot.serializer(),
            protoBuf.encodeToByteArray(ClientSnapshot.serializer(), client),
        )

        then()
        assertEquals(client.copy(detailsUpdatedAt = null), decoded)
    }
}
