# React to appointment cancellation

Kafka topic `AppointmentEvent.Cancelled` → `NotificationEventHandler` → `SendNotification`

Produced by [Cancel appointment](../appointments/cancel-appointment.md) with the reason the staff typed (`reasonKind = STATED`), by [React to client deletion](../appointments/on-client-deleted.md) for a client with an account (`reasonKind = CLIENT_REMOVED`), and by [React to user deletion](../appointments/on-user-deleted.md) for a client with an account whose employee deleted theirs (`reasonKind = EMPLOYEE_DELETED`).
Notifies the client their appointment was cancelled. A stated reason is shown as typed, or as `appointment.reason.missing` when blank; the other kinds show the translated `appointment.reason.client_removed` or `appointment.reason.employee_deleted` instead of the stored English reason.

The push is identified by the appointment (`appointment:<appointmentId>`, `type` `appointment.cancelled`, data `appointmentId` and `businessId`) so the app can open it; an event without `appointmentId` sends it without a subject, and one without `businessId` leaves that key out. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.Cancelled]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> HasAccount{clientUserId set?}
    HasAccount -- "No, the client has no account" --> NoOne([Marked processed - nobody to notify])
    HasAccount -- Yes --> Send[SendNotification to=clientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.Cancelled_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Channels[For each enabled channel, outside that transaction: senderMap.channel.send clientUserId notification]
    Channels --> Ack2([Marked processed])
```
