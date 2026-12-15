# React to an edited appointment request

Kafka topic `AppointmentEvent.RequestUpdated` → `NotificationEventHandler` → `SendNotification`

Produced by [Edit appointment request](../appointments/update-appointment-request.md) on every edit that the
client did not make themselves. Tells the client their request changed and when it now is
(`appointment.request_updated.*`, with the services when there are any). Personal appointments switch
(`NotificationType.PERSONAL_APPOINTMENT`), every channel. The event carries no name.

The push is identified by the request (`appointment_request:<requestId>`, `type`
`appointment.request_updated`, data `appointmentRequestId` and `businessId`), so it replaces an earlier push
about the same request. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.RequestUpdated]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Send[SendNotification to=clientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send clientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through appointment.request_updated_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
