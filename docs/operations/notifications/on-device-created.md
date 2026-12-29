# React to device creation

`auth.device_created` → `NotificationEventHandler` → `CreateDeviceEntry`

Produced by [Verify sign-up](../authorization/sign-up.md), [Verify sign-in](../authorization/sign-in.md), [Sign in with Telegram](../authorization/telegram-sign-in.md) and [Start a demo account](../authorization/demo-start.md). Notifications mirrors each `(authId, deviceUuid)` association independently, matching authorization. A replay preserves the row id, current token and language; a sign-in newer than the stored device (`source_updated_at`) takes over the language. A conflicting `userId` is rejected instead of changing ownership. Creation and deletion have no ordering guarantee, so a creation that happened before a deletion recorded in `deleted_device` is ignored: a late retry can't bring a deleted device back.

```mermaid
flowchart TD
    Start([Consume AuthEvent.DeviceCreated]) --> Claim{IdempotentDelivery claim for notifications}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- claimed --> Tx[[Begin transaction]]
    Tx --> Deleted{"DeletedDeviceDataSource.isDeletedSinceForShare authId deviceUuid event.occurredAt?"}
    Deleted -- yes --> Ack
    Deleted -- no --> Create["DeviceDataSource.getOrCreate authId deviceUUID userId language event.occurredAt - UPSERT with id unchanged on duplicate"]
    Create --> Read["Lock and read device WHERE auth_id and device_uuid"]
    Read --> Owner{Stored userId matches event?}
    Owner -- no --> Error[Error.OperationNotAllowed - rollback]
    Owner -- yes --> Newer{"source_updated_at null or older than event.occurredAt?"}
    Newer -- yes --> Language[Set language and source_updated_at]
    Language --> Commit[[Commit - existing token preserved]]
    Newer -- no --> Commit
    Commit --> Ack([Marked processed])
    Create -- failure --> Retry["auth.device_created_notifications_group_dlt - retries then exhausted_event"]
    Error --> Retry
```
