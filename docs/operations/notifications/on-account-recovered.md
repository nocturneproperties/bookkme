# React to a recovered account

Kafka topic `AuthEvent.AccountRecovered` → `NotificationEventHandler` → `SendNotification`

Produced by [Finish an account recovery](../authorization/finish-account-recovery.md).
Tells the user that a new passkey was added to their account with an emailed
code, and what to do if it wasn't them: delete that passkey, secure their
mailbox and contact support. The notification type is
`ACCOUNT`, so it is emailed even with the email channel off, and also goes out
on every enabled channel.

The push has the key `account_recovery` and `type` `account.access_restored`. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AuthEvent.AccountRecovered]) --> Dedup{idempotencyKey already processed by notifications?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Settings[NotificationSettingsDataSource.getByUserId userId - in a transaction]
    Settings -- none --> Dropped([Logged and dropped])
    Settings -- found --> Deliverable{"NotificationTargetDataSource.getEmail userId - a real address, not a placeholder?"}
    Deliverable -- Yes --> Channels["Send account.access_restored through every enabled channel plus EMAIL even when it is off"]
    Deliverable -- No --> ChannelsTelegram["Send account.access_restored through every enabled channel plus EMAIL and TELEGRAM even when they are off"]
    Channels --> Ack([Marked processed])
    ChannelsTelegram --> Ack
```
