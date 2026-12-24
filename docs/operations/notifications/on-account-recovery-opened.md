# React to an announced account recovery

Kafka topic `AuthEvent.AccountRecoveryOpened` → `NotificationEventHandler` → `SendNotification`

Produced by the [`auth-announceAccountRecovery` job](../scheduled-jobs.md), after an operator asked for the notice.
Tells the user to update the app, that this signs them out once, and until when
they can create a new passkey with an emailed code
([Account recovery](../../email-verification.md#account-recovery)). The
notification type is `ACCOUNT`, so it is emailed even with the email channel
off, and also goes out on every enabled channel. A user without a real email
address gets nothing, because the code couldn't reach them.

The push has the key `account_recovery` and `type` `account.recovery_opened`. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AuthEvent.AccountRecoveryOpened]) --> Dedup{idempotencyKey already processed by notifications?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Deliverable{"NotificationTargetDataSource.getEmail userId - a real address, not a placeholder?"}
    Deliverable -- No --> Ack([Marked processed])
    Deliverable -- Yes --> Settings[NotificationSettingsDataSource.getByUserId userId - in the same transaction]
    Settings -- none --> Dropped([Logged and dropped])
    Settings -- found --> Channels["Send account.recovery_opened through every enabled channel plus EMAIL even when it is off"]
    Channels --> Ack
```
