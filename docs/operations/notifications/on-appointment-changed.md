# React to an appointment the business changed

Kafka topic `AppointmentEvent.Changed` → `NotificationEventHandler` → `SendNotification`

Produced by [Update appointment](../appointments/update-appointment.md) when an upcoming appointment keeps its
employee but gets a new start or other services, and the client did not make the change themselves. Tells the
client their appointment changed. Personal appointments switch (`NotificationType.PERSONAL_APPOINTMENT`), every
channel. The event carries no name.

- A new start (`from` differs from `previousFrom`): `appointment.changed.*.moved` says when the appointment now is,
  with the services when there are any (`moved_with_services`).
- The same start with other services: `appointment.changed.*.services` says when it is and which services it now
  includes.

The push is identified by the appointment (`appointment:<appointmentId>`, `type` `appointment.changed`, data
`appointmentId` and `businessId`), so it replaces an earlier push about the same appointment. See
[Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.Changed]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Render{from == previousFrom and servicesChanged?}
    Render -- No --> Moved[appointment.changed.moved - new time, services when any]
    Render -- Yes --> Services[appointment.changed.services - which services it now includes]
    Moved --> Send[SendNotification to=clientUserId]
    Services --> Send
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send clientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through appointment.changed_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
