# React to an employee staying

Kafka topic `BusinessEvent.EmployeeStaying` → `NotificationEventHandler` → `SendNotification`

Produced by [React to a cancelled account deletion (business)](../business/on-account-deletion-cancelled.md)
when an employee who was leaving cancels the deletion of their account, once per recipient: the same
people who were told the employee is leaving.

Tells them the employee stays and clients can book them again (`employee.staying.*`). It is sent in
every channel under the business appointments switch. The event carries the employee's name, so
its outbox and parked copies are sealed under the employee's key.

The push is identified by the employee (`employee:<employeeId>`, `type` `employee.staying`, data
`businessId` and `employeeId`), so a later notice about the same employee replaces it. See
[Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume BusinessEvent.EmployeeStaying]) --> Claim{"IdempotentDelivery.claim event:notifications:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Send[SendNotification to=recipientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId recipientUserId]
    GetSettings -- found --> TypeAllowed{settings.business.appointments?}
    TypeAllowed -- No --> Suppressed([markProcessed - notification suppressed])
    TypeAllowed -- Yes --> Channels["For each enabled channel, outside that transaction - senderMap.channel.send recipientUserId notification"]
    Channels --> Processed([markProcessed - kept 1 hour])
    GetSettings -- not found - account deleted --> Dropped([markProcessed - notification dropped, logged])
    GetSettings -- throws --> Release[Release the claim] --> Dlt["Retried through business.employee_staying_notifications_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
