# React to a replaced device

`notifications.device_replaced` → `AuthEventHandler` → `DeleteReplacedDevice`

Produced by [Update push notification token](../notifications/update-push-token.md) when the account's older device holds the push token another of its devices just registered: both are the same app installation, and the older device id can't be used again. The device is deleted with its refresh token and web app cache key (`ON DELETE CASCADE`), and `auth.device_deleted` makes notifications drop its row, as for every other deleted device. A device already gone succeeds without an event. A device that signed in after the replacement is in use and stays, so a late or replayed event can't delete it.

```mermaid
flowchart TD
    Start([Consume NotificationsEvent.DeviceReplaced]) --> Claim{IdempotentDelivery claim for auth}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- claimed --> Tx[[Begin transaction]]
    Tx --> Lock["DeviceDataSource.getDeviceByAuthIdAndUUIDForUpdate authId deviceUuid - locks the device row first"]
    Lock -- absent --> Commit[[Commit]]
    Lock -- found --> Recent{signed in after replacedAt?}
    Recent -- yes --> Commit
    Recent -- no --> Delete["DeviceDataSource.deleteDevice - refresh token and cache key go with the row"]
    Delete --> Event["outbox: AuthEvent.DeviceDeleted deviceUuid authId"]
    Event --> Commit
    Commit --> Ack([Marked processed])
    Lock -- failure --> Retry["notifications.device_replaced_auth_group_dlt - retries then exhausted_event"]
```

**Consumed by:** [React to device deletion](../notifications/on-device-deleted.md) (notifications).
