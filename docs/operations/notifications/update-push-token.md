# Update push notification token

`PUT /api/notifications/{deviceUuid}/token` → `UpdatePushNotificationToken`

The route takes `authId` from `AppPrincipal` and the installation UUID from the path. The URL, request body and response remain unchanged. Only the caller's account/device association is updated; another account's association with the same installation is independent. An unknown or foreign device returns 404.

A push token belongs to one app installation, so the same account's older devices that still hold it are left over from that installation (the app got a new device id after a reinstall or cleared data) and would receive every push twice. Each of them is announced as replaced (`notifications.device_replaced`), and the authorization service deletes it like any other device: its sign-in goes, and `auth.device_deleted` removes the row here ([React to device deletion](on-device-deleted.md)), so there is one path for deleting a device. Until that round trip completes the duplicate still receives pushes. Only devices created before the registering one count, and another account's device with the same token is left alone.

```mermaid
flowchart TD
    Start([PUT /api/notifications/deviceUuid/token]) --> Auth{JWT valid?}
    Auth -- no --> R401([401 Unauthorized])
    Auth -- yes --> Caller[Read AppPrincipal.authId]
    Caller --> Tx[[Begin transaction]]
    Tx --> Update["DeviceDataSource.updateToken authId deviceUuid token - WHERE auth_id and device_uuid FOR UPDATE, sets notification_token_updated_at = now"]
    Update -- no matching account and device --> R404([404 Error.NotFound])
    Update -- success --> Older["DeviceDataSource.getOlderDevicesWithSameToken - same auth_id and token, createdAt before the registering device"]
    Older -- none --> Commit[[Commit]]
    Older -- found --> Event["outbox: NotificationsEvent.DeviceReplaced authId deviceUuid replacedBy replacedAt - one per older device"]
    Event --> Commit
    Commit --> R200([200 Updated Device])
```

**Consumed by:** [React to a replaced device](../authorization/on-device-replaced.md) (authorization).
