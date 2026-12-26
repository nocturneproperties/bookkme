# React to an announced legal document

Kafka topic `UserEvent.LegalDocumentAnnounced` → `NotificationEventHandler` → `SendNotification`

Produced by the [`user-announceLegalDocuments` job](../scheduled-jobs.md), after an operator announced a
published version ([Announcing a version](../../legal-documents.md#announcing-a-version)). Tells the user which
document has a new version, the date it takes effect, where to read it and, by email and
Telegram, what changed in the user's language. The email goes to every real address, even
with the email channel off, and the notice also goes out on every enabled channel. A user without a real address
gets it by push or Telegram only.

Unlike other notifications, the email must succeed: it is sent first, and if it fails, the handler fails before push
and Telegram, so the event is retried and finally parked ([Exhausted events](../../exhausted-events.md)). An address
the mail provider refuses for good doesn't count as a failure. When the provider accepted an email but its answer got
lost, the retry sends that email twice.

The push has the key `legal_document:<document>` and `type` `account.legal_document_announced`. See
[Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume UserEvent.LegalDocumentAnnounced]) --> Dedup{idempotencyKey already processed by notifications?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Settings[NotificationSettingsDataSource.getByUserId userId]
    Settings -- none --> Dropped([Logged and dropped])
    Settings -- found --> Address{A real email address?}
    Address -- No --> Channels[Send through push and Telegram where enabled]
    Address -- Yes --> Email[Send the email, even when the channel is off]
    Email -- failed --> Retry([Handler fails - retried up to 3 times, then parked])
    Email -- sent or refused for good --> Channels
    Channels --> Ack([Marked processed])
```
