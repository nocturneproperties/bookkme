package com.bookk.server.appointments.client.api.event

import com.bookk.core.data.eventstreaming.PersonalEvent
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AppointmentEventTest {

    private val protoBuf = ProtoBuf { encodeDefaults = true }

    private fun cancelledForDeletedClient() = AppointmentEvent.CancelledForDeletedClient(
        employeeUserId = Uuid.random(),
        from = Instant.parse("2099-03-05T14:30:00Z"),
        to = Instant.parse("2099-03-05T15:00:00Z"),
        timeZone = TimeZone.of("Europe/Kyiv"),
        businessName = "Barbershop",
        appointmentId = Uuid.random(),
        businessId = Uuid.random(),
    )

    @Test
    fun `should round trip the cancelled for deleted client event through protobuf`() = runUnitTest {
        given()
        val event = cancelledForDeletedClient()

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.CancelledForDeletedClient.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.CancelledForDeletedClient.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals(AppointmentEvent.CancelledForDeletedClient.TOPIC, decoded.topic)
    }

    @Test
    fun `should decode the cancelled for deleted client event from its pinned field numbers`() = runUnitTest {
        given()
        val event = cancelledForDeletedClient()
        val pinned = PinnedCancelledForDeletedClient(
            employeeUserId = event.employeeUserId,
            from = event.from,
            to = event.to,
            timeZone = event.timeZone,
            businessName = event.businessName,
            idempotencyKey = "key",
            topic = AppointmentEvent.CancelledForDeletedClient.TOPIC,
            appointmentId = event.appointmentId,
            businessId = event.businessId,
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.CancelledForDeletedClient.serializer(),
            protoBuf.encodeToByteArray(PinnedCancelledForDeletedClient.serializer(), pinned),
        )

        then()
        assertEquals(event.copy(idempotencyKey = "key", occurredAt = decoded.occurredAt), decoded)
    }

    @Test
    fun `should carry the requested service names in the request created event`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestCreated(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            price = "100 UAH",
            requestId = Uuid.random(),
            businessId = Uuid.random(),
            serviceNames = listOf("Haircut", "Beard trim", "Beard trim"),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestCreated.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestCreated.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should decode a cancelled event from its pinned field numbers`() = runUnitTest {
        given()
        val pinned = PinnedCancelled(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            price = "100 UAH",
            reason = "Staff unavailable",
            idempotencyKey = "key",
            topic = AppointmentEvent.Cancelled.TOPIC,
            reasonKind = CancellationReasonKind.EMPLOYEE_DELETED,
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.Cancelled.serializer(),
            protoBuf.encodeToByteArray(PinnedCancelled.serializer(), pinned),
        )

        then()
        val expected = AppointmentEvent.Cancelled(
            clientUserId = pinned.clientUserId,
            employeeUserId = pinned.employeeUserId,
            from = pinned.from,
            to = pinned.to,
            timeZone = pinned.timeZone,
            businessName = pinned.businessName,
            price = pinned.price,
            reason = pinned.reason,
            appointmentId = pinned.appointmentId,
            businessId = pinned.businessId,
            idempotencyKey = "key",
            reasonKind = CancellationReasonKind.EMPLOYEE_DELETED,
        )
        assertEquals(expected.copy(occurredAt = decoded.occurredAt), decoded)
    }

    @Test
    fun `should round trip the reason kind of a cancelled event`() = runUnitTest {
        given()
        val event = AppointmentEvent.Cancelled(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            price = "100 UAH",
            reason = "Client was removed by the business",
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            reasonKind = CancellationReasonKind.CLIENT_REMOVED,
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.Cancelled.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.Cancelled.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should decode the client visit booked event from its pinned field numbers`() = runUnitTest {
        given()
        val pinned =
            PinnedClientVisitBooked(
                Uuid.random(),
                Uuid.random(),
                Instant.fromEpochMilliseconds(1_000_000),
                "key",
                AppointmentEvent.ClientVisitBooked.TOPIC,
            )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.ClientVisitBooked.serializer(),
            protoBuf.encodeToByteArray(PinnedClientVisitBooked.serializer(), pinned),
        )

        then()
        assertEquals(
            AppointmentEvent.ClientVisitBooked(
                pinned.businessId,
                pinned.clientId,
                pinned.visitEnd,
                idempotencyKey = "key",
                occurredAt = decoded.occurredAt,
            ),
            decoded,
        )
        assertEquals(AppointmentEvent.ClientVisitBooked.TOPIC, decoded.topic)
    }

    @Test
    fun `should key the client visit booked event by client id`() = runUnitTest {
        given()
        val event = AppointmentEvent.ClientVisitBooked(
            Uuid.random(),
            Uuid.random(),
            Instant.fromEpochMilliseconds(1_000_000),
        )

        whenn()
        val partitionKey = event.partitionKey

        then()
        assertEquals(event.clientId.toString(), partitionKey)
    }

    @Test
    fun `should decode a request created event from its pinned field numbers`() = runUnitTest {
        given()
        val pinned = PinnedRequestCreated(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            price = "100 UAH",
            idempotencyKey = "key",
            topic = AppointmentEvent.RequestCreated.TOPIC,
            serviceNames = listOf("Haircut"),
            requestId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestCreated.serializer(),
            protoBuf.encodeToByteArray(PinnedRequestCreated.serializer(), pinned),
        )

        then()
        val expected = AppointmentEvent.RequestCreated(
            clientUserId = pinned.clientUserId,
            employeeUserId = pinned.employeeUserId,
            from = pinned.from,
            to = pinned.to,
            timeZone = pinned.timeZone,
            price = pinned.price,
            requestId = pinned.requestId,
            businessId = pinned.businessId,
            idempotencyKey = "key",
            serviceNames = pinned.serviceNames,
        )
        assertEquals(expected.copy(occurredAt = decoded.occurredAt), decoded)
    }

    @Test
    fun `should carry the request id in the request created event`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestCreated(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            price = "100 UAH",
            requestId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestCreated.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestCreated.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should decode a request approved event from its pinned field numbers`() = runUnitTest {
        given()
        val pinned = PinnedRequestApproved(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            address = "Main street 1",
            price = "100 UAH",
            idempotencyKey = "key",
            topic = AppointmentEvent.RequestApproved.TOPIC,
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestApproved.serializer(),
            protoBuf.encodeToByteArray(PinnedRequestApproved.serializer(), pinned),
        )

        then()
        val expected = AppointmentEvent.RequestApproved(
            clientUserId = pinned.clientUserId,
            employeeUserId = pinned.employeeUserId,
            from = pinned.from,
            to = pinned.to,
            timeZone = pinned.timeZone,
            businessName = pinned.businessName,
            address = pinned.address,
            price = pinned.price,
            appointmentId = pinned.appointmentId,
            businessId = pinned.businessId,
            idempotencyKey = "key",
        )
        assertEquals(expected.copy(occurredAt = decoded.occurredAt), decoded)
        assertEquals(AppointmentEvent.RequestApproved.TOPIC, decoded.topic)
    }

    @Test
    fun `should decode a request rejected event from its pinned field numbers`() = runUnitTest {
        given()
        val pinned = PinnedRequestRejected(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            price = "100 UAH",
            declineReason = "Fully booked",
            idempotencyKey = "key",
            topic = AppointmentEvent.RequestRejected.TOPIC,
            requestId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestRejected.serializer(),
            protoBuf.encodeToByteArray(PinnedRequestRejected.serializer(), pinned),
        )

        then()
        val expected = AppointmentEvent.RequestRejected(
            clientUserId = pinned.clientUserId,
            employeeUserId = pinned.employeeUserId,
            from = pinned.from,
            to = pinned.to,
            timeZone = pinned.timeZone,
            businessName = pinned.businessName,
            price = pinned.price,
            declineReason = pinned.declineReason,
            requestId = pinned.requestId,
            businessId = pinned.businessId,
            idempotencyKey = "key",
        )
        assertEquals(expected.copy(occurredAt = decoded.occurredAt), decoded)
        assertEquals(AppointmentEvent.RequestRejected.TOPIC, decoded.topic)
    }

    @Test
    fun `should carry the appointment id in the request approved event`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestApproved(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            address = "Main street 1",
            price = "100 UAH",
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestApproved.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestApproved.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should carry the request id in the request rejected event`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestRejected(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            price = "100 UAH",
            declineReason = "Fully booked",
            requestId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestRejected.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestRejected.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
    }

    @Test
    fun `should carry the request and its employee in the request resolved event`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestResolved(requestId = Uuid.random(), employeeUserId = Uuid.random())

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestResolved.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestResolved.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals("appointment.request_resolved", decoded.topic)
    }

    @Test
    fun `should not treat a resolved request as personal data`() = runUnitTest {
        given()
        val event: AppointmentEvent = AppointmentEvent.RequestResolved(
            requestId = Uuid.random(),
            employeeUserId = Uuid.random(),
        )

        whenn()
        val personal = event is PersonalEvent

        then()
        assertFalse(personal)
    }

    @Test
    fun `should not treat a new request as personal data`() = runUnitTest {
        given()
        val event: AppointmentEvent = AppointmentEvent.RequestCreated(
            clientUserId = Uuid.random(),
            employeeUserId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            price = "100 UAH",
            requestId = Uuid.random(),
            businessId = Uuid.random(),
        )

        whenn()
        val personal = event is PersonalEvent

        then()
        assertFalse(personal)
    }

    @Test
    fun `should round trip the reminder events through protobuf`() = runUnitTest {
        given()
        val reminder = AppointmentEvent.Reminder(
            clientUserId = Uuid.random(),
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            address = "1 Main St",
            serviceNames = listOf("Haircut"),
        )
        val employeeReminder = AppointmentEvent.EmployeeReminder(
            employeeUserId = Uuid.random(),
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            serviceNames = listOf("Haircut"),
        )
        val daySummary = AppointmentEvent.EmployeeDaySummary(
            employeeUserId = Uuid.random(),
            businessId = Uuid.random(),
            businessName = "Barbershop",
            timeZone = TimeZone.of("Europe/Kyiv"),
            date = LocalDate(2099, 3, 6),
            appointmentCount = 4,
            firstStart = Instant.parse("2099-03-06T07:00:00Z"),
        )

        whenn()
        val decodedReminder = protoBuf.decodeFromByteArray(
            AppointmentEvent.Reminder.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.Reminder.serializer(), reminder),
        )
        val decodedEmployeeReminder = protoBuf.decodeFromByteArray(
            AppointmentEvent.EmployeeReminder.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.EmployeeReminder.serializer(), employeeReminder),
        )
        val decodedDaySummary = protoBuf.decodeFromByteArray(
            AppointmentEvent.EmployeeDaySummary.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.EmployeeDaySummary.serializer(), daySummary),
        )

        then()
        assertEquals(reminder, decodedReminder)
        assertEquals(employeeReminder, decodedEmployeeReminder)
        assertEquals(daySummary, decodedDaySummary)
        assertEquals("appointment.reminder", decodedReminder.topic)
        assertEquals("appointment.employee_reminder", decodedEmployeeReminder.topic)
        assertEquals("appointment.employee_day_summary", decodedDaySummary.topic)
    }

    @Test
    fun `should round trip the left without employee event through protobuf`() = runUnitTest {
        given()
        val event = AppointmentEvent.LeftWithoutEmployee(
            recipientUserId = Uuid.random(),
            businessId = Uuid.random(),
            businessName = "Barbershop",
            employeeId = Uuid.random(),
            appointmentCount = 3,
            requestCount = 1,
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.LeftWithoutEmployee.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.LeftWithoutEmployee.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals("appointment.left_without_employee", decoded.topic)
    }

    @Test
    fun `should round trip the reassigned event through protobuf`() = runUnitTest {
        given()
        val event = AppointmentEvent.Reassigned(
            recipientUserId = Uuid.random(),
            role = ReassignmentRole.CLIENT,
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            serviceNames = listOf("Haircut", "Beard"),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.Reassigned.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.Reassigned.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals("appointment.reassigned", decoded.topic)
    }

    @Test
    fun `should round trip a reassigned event for the previous employee`() = runUnitTest {
        given()
        val event = AppointmentEvent.Reassigned(
            recipientUserId = Uuid.random(),
            role = ReassignmentRole.PREVIOUS_EMPLOYEE,
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.UTC,
            businessName = "Barbershop",
            serviceNames = emptyList(),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.Reassigned.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.Reassigned.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals(ReassignmentRole.PREVIOUS_EMPLOYEE, decoded.role)
    }

    @Test
    fun `should round trip the request updated event through protobuf`() = runUnitTest {
        given()
        val event = AppointmentEvent.RequestUpdated(
            clientUserId = Uuid.random(),
            requestId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            serviceNames = listOf("Haircut"),
            previousFrom = Instant.parse("2099-03-04T10:00:00Z"),
            servicesChanged = true,
            employeeChanged = true,
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.RequestUpdated.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.RequestUpdated.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals("appointment.request_updated", decoded.topic)
    }

    @Test
    fun `should round trip the changed event through protobuf`() = runUnitTest {
        given()
        val event = AppointmentEvent.Changed(
            clientUserId = Uuid.random(),
            appointmentId = Uuid.random(),
            businessId = Uuid.random(),
            from = Instant.parse("2099-03-05T14:30:00Z"),
            to = Instant.parse("2099-03-05T15:00:00Z"),
            previousFrom = Instant.parse("2099-03-04T10:00:00Z"),
            servicesChanged = true,
            timeZone = TimeZone.of("Europe/Kyiv"),
            businessName = "Barbershop",
            serviceNames = listOf("Haircut", "Beard"),
        )

        whenn()
        val decoded = protoBuf.decodeFromByteArray(
            AppointmentEvent.Changed.serializer(),
            protoBuf.encodeToByteArray(AppointmentEvent.Changed.serializer(), event),
        )

        then()
        assertEquals(event, decoded)
        assertEquals("appointment.changed", decoded.topic)
    }

    @Test
    fun `should not treat reminders as personal data`() = runUnitTest {
        given()
        val events: List<AppointmentEvent> = listOf(
            AppointmentEvent.Reminder(
                clientUserId = Uuid.random(),
                appointmentId = Uuid.random(),
                businessId = Uuid.random(),
                from = Instant.parse("2099-03-05T14:30:00Z"),
                to = Instant.parse("2099-03-05T15:00:00Z"),
                timeZone = TimeZone.UTC,
                businessName = "Barbershop",
                address = "1 Main St",
            ),
            AppointmentEvent.EmployeeReminder(
                employeeUserId = Uuid.random(),
                appointmentId = Uuid.random(),
                businessId = Uuid.random(),
                from = Instant.parse("2099-03-05T14:30:00Z"),
                to = Instant.parse("2099-03-05T15:00:00Z"),
                timeZone = TimeZone.UTC,
                businessName = "Barbershop",
            ),
            AppointmentEvent.EmployeeDaySummary(
                employeeUserId = Uuid.random(),
                businessId = Uuid.random(),
                businessName = "Barbershop",
                timeZone = TimeZone.UTC,
                date = LocalDate(2099, 3, 6),
                appointmentCount = 1,
                firstStart = Instant.parse("2099-03-06T07:00:00Z"),
            ),
        )

        whenn()
        val personal = events.filterIsInstance<PersonalEvent>()

        then()
        assertEquals(emptyList<PersonalEvent>(), personal)
    }
}

@Serializable
private data class PinnedCancelledForDeletedClient(
    @ProtoNumber(1) val employeeUserId: Uuid,
    @ProtoNumber(2) val from: Instant,
    @ProtoNumber(3) val to: Instant,
    @ProtoNumber(4) val timeZone: TimeZone,
    @ProtoNumber(5) val businessName: String,
    @ProtoNumber(6) val idempotencyKey: String,
    @ProtoNumber(7) val topic: String,
    @ProtoNumber(9) val appointmentId: Uuid,
    @ProtoNumber(10) val businessId: Uuid,
)

@Serializable
private data class PinnedCancelled(
    @ProtoNumber(1) val clientUserId: Uuid?,
    @ProtoNumber(3) val employeeUserId: Uuid,
    @ProtoNumber(5) val from: Instant,
    @ProtoNumber(6) val to: Instant,
    @ProtoNumber(7) val timeZone: TimeZone,
    @ProtoNumber(9) val businessName: String,
    @ProtoNumber(10) val price: String,
    @ProtoNumber(11) val reason: String,
    @ProtoNumber(12) val idempotencyKey: String,
    @ProtoNumber(13) val topic: String,
    @ProtoNumber(14) val reasonKind: CancellationReasonKind,
    @ProtoNumber(15) val appointmentId: Uuid,
    @ProtoNumber(16) val businessId: Uuid,
)

@Serializable
private data class PinnedRequestCreated(
    @ProtoNumber(1) val clientUserId: Uuid,
    @ProtoNumber(3) val employeeUserId: Uuid,
    @ProtoNumber(5) val from: Instant,
    @ProtoNumber(6) val to: Instant,
    @ProtoNumber(7) val timeZone: TimeZone,
    @ProtoNumber(10) val price: String,
    @ProtoNumber(11) val idempotencyKey: String,
    @ProtoNumber(12) val topic: String,
    @ProtoNumber(14) val serviceNames: List<String>,
    @ProtoNumber(15) val requestId: Uuid,
    @ProtoNumber(16) val businessId: Uuid,
)

@Serializable
private data class PinnedRequestApproved(
    @ProtoNumber(1) val clientUserId: Uuid,
    @ProtoNumber(3) val employeeUserId: Uuid,
    @ProtoNumber(5) val from: Instant,
    @ProtoNumber(6) val to: Instant,
    @ProtoNumber(7) val timeZone: TimeZone,
    @ProtoNumber(8) val businessName: String,
    @ProtoNumber(9) val address: String,
    @ProtoNumber(10) val price: String,
    @ProtoNumber(11) val idempotencyKey: String,
    @ProtoNumber(12) val topic: String,
    @ProtoNumber(13) val appointmentId: Uuid,
    @ProtoNumber(14) val businessId: Uuid,
)

@Serializable
private data class PinnedRequestRejected(
    @ProtoNumber(1) val clientUserId: Uuid,
    @ProtoNumber(3) val employeeUserId: Uuid,
    @ProtoNumber(5) val from: Instant,
    @ProtoNumber(6) val to: Instant,
    @ProtoNumber(7) val timeZone: TimeZone,
    @ProtoNumber(9) val businessName: String,
    @ProtoNumber(10) val price: String,
    @ProtoNumber(11) val declineReason: String,
    @ProtoNumber(12) val idempotencyKey: String,
    @ProtoNumber(13) val topic: String,
    @ProtoNumber(14) val requestId: Uuid,
    @ProtoNumber(15) val businessId: Uuid,
)

@Serializable
private data class PinnedClientVisitBooked(
    @ProtoNumber(1) val businessId: Uuid,
    @ProtoNumber(2) val clientId: Uuid,
    @ProtoNumber(3) val visitEnd: Instant,
    @ProtoNumber(4) val idempotencyKey: String,
    @ProtoNumber(5) val topic: String,
)
