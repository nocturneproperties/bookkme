# React to appointment request approval

Kafka topic `AppointmentEvent.RequestApproved` → `NotificationEventHandler` → `SendNotification`

Produced from two places that share the same underlying approval code:
[Create appointment from a pending
request](../appointments/create-appointment-from-request.md), and the
automatic-approval branch inside [Create appointment
request](../appointments/create-appointment-request.md) (when the business
has `automaticApproval` on). Notifies the client their request was
accepted.

The push is identified by the new appointment (`appointment:<appointmentId>`, `type` `appointment.request_approved`, data `appointmentId` and `businessId`) so the app can open it; an event without `appointmentId` sends it without a subject, and one without `businessId` leaves that key out. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.RequestApproved]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=clientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.RequestApproved_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Channels[For each enabled channel, outside that transaction: senderMap.channel.send clientUserId notification]
    Channels --> Ack2([Marked processed])
```
