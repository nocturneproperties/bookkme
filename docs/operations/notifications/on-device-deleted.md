# React to device deletion

`auth.device_deleted` → `NotificationEventHandler` → `DeleteDeviceByUUID`

Produced by [Delete account](../authorization/delete-account.md), the [inactive-device, dormant-account and erasure-replay jobs](../scheduled-jobs.md), and [React to a replaced device](../authorization/on-device-replaced.md). Deletes only the named account's device association. An absent row is already deleted and succeeds. The deletion is remembered in `deleted_device` for 60 days, so a creation or language change that happened before it is ignored when it arrives late. A device that signed in again after the deletion is kept. A legacy event with no `authId` is retried and parked for manual reconciliation; it never deletes every account sharing a UUID.

```mermaid
flowchart TD
    Start([Consume AuthEvent.DeviceDeleted]) --> Claim{IdempotentDelivery claim for notifications}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- claimed --> Scope{authId is not NIL?}
    Scope -- no --> Missing[IllegalArgumentException - account missing]
    Scope -- yes --> Tx[[Begin transaction]]
    Tx --> Mark["DeletedDeviceDataSource.markDeleted authId deviceUUID event.occurredAt - keeps the latest"]
    Mark --> Delete["DeviceDataSource.deleteUpdatedBy authId deviceUUID event.occurredAt - only a row whose source_updated_at is null or not newer"]
    Delete -- row absent, newer or deleted --> Commit[[Commit]]
    Commit --> Ack([Marked processed])
    Missing --> Retry["auth.device_deleted_notifications_group_dlt - retries then exhausted_event"]
    Delete -- failure --> Retry
```
