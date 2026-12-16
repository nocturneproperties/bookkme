# Get the cache key

`GET /api/auth/cache_key` → `GetCacheKey`

Returns the 256-bit key that the web app encrypts its local SQLite cache
with, so the browser never stores the key and a copy of its storage can't be
opened once the key is gone. The key belongs to the calling device
(`principal.deviceId`), not to the account: it is random, created on the
first request of a signed-in device, and the same on every later request.
It lives in `authorization.device_cache_key` (not on NocoDB), wrapped by the
master key and bound to the device id, so a database dump alone can't open a
cache. It is deleted
when the device signs out ([Sign out](sign-out.md), or a reused refresh
token in [Refresh access token](refresh-token.md)), and with the device row
(`auth-deleteInactiveDevices`, 30 days without a sign-in) or the account
(erasure), both through `ON DELETE CASCADE`. A device that signs in again
gets a new key, so the web app must drop a cache it can't open. The response
carries `Cache-Control: no-store`, and the key is never logged. The personal
data export only says which devices have one (`DeviceExport.cacheKeyStored`).

The device row is locked first, so two first requests of one device can't
create two keys, and a sign-out of the device waits for the request (or the
other way round). An access token stays valid for up to 5 minutes after its
device signed out, so a signed-out device answers 404 instead of getting a
new key.

```mermaid
flowchart TD
    Start([GET /api/auth/cache_key]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Tx[[Begin transaction]]
    Tx --> Lock[DeviceDataSource.getDeviceByIdForUpdate principal.deviceId - locks the device row first]
    Lock -- device absent --> R404([404])
    Lock -- found --> SignedIn{device.isSignedIn?}
    SignedIn -- No --> R404
    SignedIn -- Yes --> Read[CacheKeyDataSource.get deviceId]
    Read -- found --> Unwrap[unwrap with the master key, bound to deviceId]
    Unwrap --> Commit[[Commit]]
    Read -- none --> Create[CacheKeyDataSource.create deviceId, 32 bytes from SecureRandom, stored wrapped by the master key]
    Create --> Commit
    Commit --> R200([200 CacheKey, Cache-Control no-store])
```
