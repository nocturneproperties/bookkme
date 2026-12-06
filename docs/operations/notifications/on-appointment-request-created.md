# React to appointment request creation

Kafka topic `AppointmentEvent.RequestCreated` → `NotificationEventHandler` → `SendNotification`

Produced by [Create appointment request](../appointments/create-appointment-request.md)
(the manual-approval path only — see [Send
notification](#shared-send-notification-behavior) below). Notifies the
employee a new request is waiting for them, with its date; the email also
lists the services (a service booked more than once as `name ×count`) and the
price. The push carries the request id as its subject (Android tag and APNs
collapse id `appointment_request:<requestId>`, data `type`
`appointment.request_created`, `appointmentRequestId` and `businessId`), so
the app can remove it once the request is handled and open it in the right
business; see [Push
notifications](../../push-notifications.md). An event without `requestId`
sends the push without them, and one without `businessId` (published before
0.22.0) leaves that key out.

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.RequestCreated]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=employeeUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId employeeUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.RequestCreated_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.business.appointments?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Channels[For each enabled channel, outside that transaction: senderMap.channel.send employeeUserId notification]
    Channels --> Ack2([Marked processed])
```

### Shared `SendNotification` behavior

Every `AppointmentEvent.*` and `BusinessEvent.EmployeeInvitation*` reaction
below funnels through the same `SendNotification` operation: look up the
recipient's settings, skip silently if the notification type is disabled
(appointment notifications are user-suppressible; employee-invitation ones
are not — see [Invite employee](../business/create-employee-invitation.md)'s
diagram), then fan out to every channel (push/email/etc.) the recipient has
enabled.
