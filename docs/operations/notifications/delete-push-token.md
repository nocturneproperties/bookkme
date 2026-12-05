# Remove push notification token

`DELETE /api/notifications/{deviceUuid}/token` → `DeletePushNotificationToken`

The route takes `authId` from `AppPrincipal` and the installation UUID from the path. Only the caller's account/device association loses its token; another account's association with the same installation keeps its own. Removing a token that is already gone still answers 204. An unknown or foreign device returns 404. The device gets no pushes until the app sends a token again with `PUT`.

```mermaid
flowchart TD
    Start([DELETE /api/notifications/deviceUuid/token]) --> Auth{JWT valid?}
    Auth -- no --> R401([401 Unauthorized])
    Auth -- yes --> Caller[Read AppPrincipal.authId]
    Caller --> Tx[[Begin transaction]]
    Tx --> Clear["DeviceDataSource.updateToken authId deviceUuid null - WHERE auth_id and device_uuid FOR UPDATE, sets notification_token = NULL and notification_token_updated_at = now"]
    Clear -- no matching account and device --> R404([404 Error.NotFound])
    Clear -- success --> Commit[[Commit]]
    Commit --> R204([204 No Content])
```
