# Verify sign-in

`POST /api/auth/sign_in` → `SignIn`

Verifies the assertion produced against the challenge from `GET
/api/auth/passkey/sign_in/challenge`, then either registers this device as
new or just refreshes its language if it already signed in before — either
way a token pair is minted for it.

With `cookieSession` set (the web app outside Telegram), the route puts the
refresh token in a `__Secure-refresh_token` cookie instead of the body:
`HttpOnly; Secure; SameSite=Strict; Path=/api/auth/refresh`, `Max-Age` until
the token expires, no `Domain`. The body then carries only the access token.
A failed sign-in sets no cookie. [Sign-up](sign-up.md) does the same.

```mermaid
flowchart TD
    Start([POST /api/auth/sign_in]) --> Tx[[Begin transaction]]
    Tx --> Verify[FinishAssertion request]
    Verify -- no stored passkey for the credential id and user handle, checked before the signature --> R422au([422 PASSKEY_UNKNOWN 26])
    Verify -- no user handle, signature, challenge or origin invalid --> R422a([422 PASSKEY_OWNER_NOT_FOUND 7])
    Verify -- missing, expired or already taken challenge --> R422b([422 CHALLENGE_WINDOW_EXPIRED 6])
    Verify -- malformed assertion or lookup failure --> R422c([422 VERIFICATION_FAILED 4])
    Verify -- ok credentials --> InsertDevice[DeviceDataSource.insertDevice ownerId uuid name language]
    InsertDevice -- new device row --> DeviceCreatedEvt[eventProducer.send AuthEvent.DeviceCreated authId deviceUuid userId language]
    InsertDevice -- device already exists --> UpdateLang[DeviceDataSource.updateLanguage ownerId uuid language]
    UpdateLang --> LangEvt[eventProducer.send AuthEvent.DeviceLanguageUpdated authId deviceUuid language]
    DeviceCreatedEvt --> GenToken[GenerateAuthToken InitialAuthentication ownerId deviceUuid - also AccountDataSource.recordActivity]
    LangEvt --> GenToken
    GenToken --> Cookie{cookieSession?}
    Cookie -- No --> R200([200 AuthTokens])
    Cookie -- Yes --> R200c([200 AuthTokens without refreshToken + Set-Cookie refresh token])
```

**Consumed by:** `AuthEvent.DeviceCreated` → [notifications: mirror the new
device](../notifications/on-device-created.md). `AuthEvent.DeviceLanguageUpdated`
→ [notifications: update the device's locale](../notifications/on-device-language-updated.md).
