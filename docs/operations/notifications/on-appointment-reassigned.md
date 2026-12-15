# React to an appointment given to another employee

Kafka topic `AppointmentEvent.Reassigned` → `NotificationEventHandler` → `SendNotification`

Produced by [Update appointment](../appointments/update-appointment.md) when staff give an appointment to
another employee, for example one left without an employee after its employee deleted their account.
One event carries everyone to tell; whoever made the change is left out (null), and so are a client
without an account and a previous employee whose account was erased.

- The client gets `appointment.reassigned.*`: their appointment (services, business, time) is now with
  another specialist. Personal appointments switch (`NotificationType.PERSONAL_APPOINTMENT`).
- The new employee gets `appointment.assigned.*`: they were given an appointment (services, business,
  time). Business appointments switch (`NotificationType.BUSINESS_APPOINTMENT`).
- The previous employee gets `appointment.unassigned.*`: their appointment (services, business, time) was
  given to another employee. Business appointments switch.

All are sent in every channel (no priority channels: they are rare). The event carries no name. Every
push is identified by the appointment (`appointment:<appointmentId>`, data `appointmentId` and
`businessId`), with `type` `appointment.reassigned` for the client, `appointment.assigned` for the new
employee and `appointment.unassigned` for the previous one, so a later cancellation or reminder of the same appointment replaces them. See
[Push notifications](../../push-notifications.md).

The client is told first, then the new employee, then the previous one. If one send fails, the event is
retried and the ones that already went out can go out again.

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.Reassigned]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> HasClient{clientUserId set?}
    HasClient -- Yes --> SendClient["SendNotification to=clientUserId - appointment.reassigned, settings.personal.appointments"]
    HasClient -- No --> HasEmployee
    SendClient --> HasEmployee{employeeUserId set?}
    HasEmployee -- Yes --> SendEmployee["SendNotification to=employeeUserId - appointment.assigned, settings.business.appointments"]
    HasEmployee -- No --> HasPrevious
    SendEmployee --> HasPrevious{previousEmployeeUserId set?}
    HasPrevious -- Yes --> SendPrevious["SendNotification to=previousEmployeeUserId - appointment.unassigned, settings.business.appointments"]
    HasPrevious -- No --> Result
    SendPrevious --> Result{every send succeeded?}
    Result -- Yes --> Processed([markProcessed - kept 1 hour])
    Result -- No --> Release[Release the claim] --> Dlt["Retried through appointment.reassigned_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```

Each `SendNotification` reads the recipient's settings in a transaction (`NotificationSettingsDataSource.getByUserId`),
drops the notice when the type is switched off or the account is gone, and sends on each enabled channel outside
that transaction, as in [React to appointments left without an employee](on-appointment-left-without-employee.md).
