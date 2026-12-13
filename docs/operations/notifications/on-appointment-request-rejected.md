# React to appointment request decline

Kafka topic `AppointmentEvent.RequestRejected` → `NotificationEventHandler` → `SendNotification`

Produced by [Decline appointment request](../appointments/decline-appointment-request.md).
Notifies the client their request was declined.

The push is identified by the request (`appointment_request:<requestId>`, `type` `appointment.request_rejected`, data `appointmentRequestId` and `businessId`) so the app can open it; an event without `requestId` sends it without a subject, and one without `businessId` leaves that key out. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.RequestRejected]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=clientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.RequestRejected_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Channels[For each enabled channel, outside that transaction: senderMap.channel.send clientUserId notification]
    Channels --> Ack2([Marked processed])
```
