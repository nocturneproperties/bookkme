# React to an edited appointment request

Kafka topic `AppointmentEvent.RequestUpdated` → `NotificationEventHandler` → `SendNotification`

Produced by [Edit appointment request](../appointments/update-appointment-request.md) when an edit the client did
not make changes the date, the employee or the services, and by [Move an employee's
bookings](../appointments/reassign-employee-bookings.md). Tells the client their request changed. Personal
appointments switch (`NotificationType.PERSONAL_APPOINTMENT`), every channel. The event carries no name. The text
says the most important change, with the services when there are any:

- Another employee (`employeeChanged`): `appointment.request_updated.*.specialist`, the request and its time are
  now with another specialist.
- A new start (`from` differs from `previousFrom`): `appointment.request_updated.*.moved`, when it now is.
- The same start with other services (`servicesChanged`): `appointment.request_updated.*.services`, which services
  it now includes.

The push is identified by the request (`appointment_request:<requestId>`, `type`
`appointment.request_updated`, data `appointmentRequestId` and `businessId`), so it replaces an earlier push
about the same request. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.RequestUpdated]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Render{employeeChanged? else from == previousFrom and servicesChanged?}
    Render -- employee changed --> Specialist[appointment.request_updated.specialist]
    Render -- services only --> Services[appointment.request_updated.services]
    Render -- otherwise --> Moved[appointment.request_updated.moved]
    Specialist --> Send[SendNotification to=clientUserId]
    Services --> Send
    Moved --> Send
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- found --> TypeAllowed{settings.personal.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send clientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through appointment.request_updated_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
