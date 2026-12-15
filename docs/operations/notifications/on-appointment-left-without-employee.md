# React to appointments left without an employee

Kafka topic `AppointmentEvent.LeftWithoutEmployee` → `NotificationEventHandler` → `SendNotification`

Produced by [React to user deletion (appointments)](../appointments/on-user-deleted.md) when an
employee's account is erased while they still have upcoming appointments or pending requests in a
business they don't own. Those stay scheduled or pending with no employee; nothing is cancelled and
the clients are not told. One event goes to each person who must sort them out: the business owner
and every user with a non-suspended appointments update grant, minus the erased user.

Tells them that an employee of the business deleted their account, how many appointments and
requests now have no employee (`appointment.left_without_employee.*`, the count sentence chosen by
which counts are not zero), and, in the email and Telegram forms, to contact each client to agree
what happens next and then give the appointment to another employee or cancel it. It is sent in
every channel (no priority channels: it is rare and needs action), under the business appointments
switch. The event carries no name, since it is sent by the erasure.

The push is identified by the employee who left (`employee:<employeeId>`, `type`
`appointment.left_without_employee`, data `businessId` and `employeeId`), so the app can list that
employee's appointments and requests (the history filters take `employeeId`). See
[Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.LeftWithoutEmployee]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Send[SendNotification to=recipientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId recipientUserId]
    GetSettings -- found --> TypeAllowed{settings.business.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send recipientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through appointment.left_without_employee_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
