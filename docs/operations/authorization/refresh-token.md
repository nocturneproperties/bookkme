# Refresh access token

`POST /api/auth/refresh` (header `Authorization: Bearer <refresh token>`, or the `__Secure-refresh_token` cookie) → `RefreshToken`

Rotates the access/refresh pair for a device. The `Authorization` header is
read directly by the route (not through `AppPrincipal`, since the access
token has typically expired); `GenerateAuthToken` validates the refresh
token against the device's stored hash and issues a new pair.

Without the header, the route reads the refresh token cookie that a
cookie-session [sign-in](sign-in.md) set. It then answers like a
cookie-session sign-in: the new refresh token goes into the cookie and not
the body. A refusal (`INVALID_CREDENTIALS`, `DEMO_EXPIRED`) also expires the
cookie, so a revoked session, a reused cookie or an account erased after
its deletion leaves no cookie behind; any other failure (a 409 conflict)
keeps it for the retry. The header wins when both are sent. The browser
shares the cookie between its tabs, so the web app must refresh under a
cross-tab lock (Web Locks): two tabs sending the same cookie at once look
exactly like a reused token and sign the device out.

```mermaid
flowchart TD
    Start([POST /api/auth/refresh]) --> HeaderCheck{Authorization Bearer header present?}
    HeaderCheck -- No --> CookieCheck{refresh token cookie present?}
    CookieCheck -- No --> R401a([401 Unauthorized])
    CookieCheck -- Yes --> Lock
    HeaderCheck -- Yes --> Lock[DeviceDataSource.getDeviceByRefreshTokenIdForUpdate - locks the device row first]
    Lock --> Gen[GenerateAuthToken checks the token against the locked device]
    Gen -- token invalid/expired/mismatched hash --> R401([401 INVALID_CREDENTIALS 8])
    Gen -- demo account, now at or after authentication.demo_expires_at --> R401demo([401 DEMO_EXPIRED 27 - nothing written])
    Gen -- token matches the device's previous refresh token --> Revoke[DeviceDataSource.deleteTokenFromDevice - device signed out]
    Revoke --> RevokeKey[CacheKeyDataSource.delete - the device's web app cache key goes too]
    RevokeKey --> SignedOut["outbox: AuthEvent.DeviceSignedOut - committed with the revocation"]
    SignedOut --> Count[auth_refresh_token_reused_total + 1, after the commit]
    Count --> R401
    Gen -- valid --> Activity[AccountDataSource.recordActivity authId - last_active_at = now and dormancy_stage = ACTIVE, written at most once a day unless a dormancy warning is pending]
    Activity --> Rotate[Rotate device refresh_token_hash + previous_refresh_token_hash]
    Rotate --> R200([200 AuthTokens - new access/refresh pair; from a cookie the refresh token goes into the cookie instead])
    R401 -. from a cookie .-> Expire([Set-Cookie expiring the refresh token cookie])
    R401demo -. from a cookie .-> Expire
```

A demo account (`authentication.demo_expires_at` set) refreshes like any
other until its demo ends, with three differences: its access token carries
the `demo` claim and expires no later than the demo, its refresh token is
stored with `refresh_token_expires_at` = the demo's end + 7 days (so the
[demo upgrade](demo-upgrade.md) can still find the device in the grace
period), and from the demo's end on the refresh answers `DEMO_EXPIRED`
without rotating anything.

Refreshing counts as activity for [dormant-account deletion](../scheduled-jobs.md)
(`auth-handleDormantAccounts`): the app refreshes almost every time it opens,
since access tokens live 5 minutes. Sign-in records it too, through the
same `GenerateAuthToken`, which matters because refresh tokens expire and
inactive devices are deleted after 30 days.

A refresh token that was already exchanged and comes back is what a stolen
token looks like, so its device is signed out: the transaction commits the
revocation and returns, and the operation fails with `INVALID_CREDENTIALS`
only after the commit (throwing inside the transaction would roll the
revocation back). The revocation sends `AuthEvent.DeviceSignedOut` like
[Sign out](sign-out.md), so the device also stops receiving pushes. The
counter feeds the `RefreshTokenReused` alert.

The device row is locked as the transaction's first statement, so two
refreshes of one device run one after the other; the app refreshes under a
mutex, so a second refresh with the same token is never a client race.
