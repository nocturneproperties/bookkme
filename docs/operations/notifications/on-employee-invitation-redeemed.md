# React to an employee joining the business

Kafka topic `BusinessEvent.EmployeeInvitationRedeemed` → `NotificationEventHandler` → `SendNotification`

Produced by [Join business](../business/join-business.md).
Notifies the inviter (not the newly-joined employee) that their invitation
was redeemed. Always allowed, channel selection only.

The push is identified by the new employee (`employee:<employeeId>`, `type` `employee.invitation_redeemed`, data `businessId` and `employeeId`) so the app can open them; an event without `employeeId` sends it without a subject. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume BusinessEvent.EmployeeInvitationRedeemed]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=inviterUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId inviterUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to BusinessEvent.EmployeeInvitationRedeemed_dlt topic, logged - no auto-retry])
    GetSettings -- found --> Channels[For each enabled channel, outside that transaction: senderMap.channel.send inviterUserId notification - always allowed]
    Channels --> Ack([Marked processed])
```
