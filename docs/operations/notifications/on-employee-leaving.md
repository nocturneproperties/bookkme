# React to an employee leaving

Kafka topic `BusinessEvent.EmployeeLeaving` → `NotificationEventHandler` → `SendNotification`

Produced by [React to a scheduled account deletion (business)](../business/on-account-deletion-scheduled.md)
when an employee asks to delete their account, once per recipient: the business owner and every
user with a non-suspended appointments update grant, minus the leaving employee.

Tells them who is leaving which business and when (`leavesAt`, written in the business time zone),
that clients can no longer book them, and to give the employee's appointments and requests to
other employees before then (`employee.leaving.*`). It is sent in every channel (no priority
channels: it is rare and needs action), under the business appointments switch. The event carries
the employee's name, so its outbox and parked copies are sealed under the employee's key.

The push is identified by the employee (`employee:<employeeId>`, `type` `employee.leaving`, data
`businessId` and `employeeId`), so a later notice about the same employee replaces it. See
[Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume BusinessEvent.EmployeeLeaving]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Send[SendNotification to=recipientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId recipientUserId]
    GetSettings -- found --> TypeAllowed{settings.business.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send recipientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through business.employee_leaving_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
