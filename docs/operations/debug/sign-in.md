# Sign in without a passkey (dev only)

`POST /api/debug/sign_in` → `SignInWithoutPasskey`

Signs a device in to the account with the given email, or creates the account
when there is none, with no passkey, email code or other proof. The route
belongs to the debug service (`service/debug`), a separate container that only
the dev setup starts. No other service depends on its code, and it is never
published or deployed.

The service uses auth's own code and database, so its tokens are the same as
auth's: it reads the same signing keys and names the same issuer. It only
writes events to auth's outbox; the running auth service or single server
delivers them.

Only `email` and `deviceInfo` are needed for an existing account, a demo or
Telegram one included. A new account is named after the part of the email
before `@` when `name` is left out, its email is stored without being verified,
and `acceptedDocuments` must name the version in effect of every published
document, as on [sign-up](../authorization/sign-up.md). It has no passkey, so
actions that need a passkey confirmation can't be confirmed until one is added.

A user left without an account, because an earlier call stopped halfway, gets
one on the next call. Calls run one at a time, so two devices signing in with
the same new email share one account.

```mermaid
flowchart TD
    Start([POST /api/debug/sign_in]) --> Email{Valid email?}
    Email -- No --> R422a([422 INVALID_EMAIL_FORMAT 2])
    Email -- Yes --> Find[UserClient.getUserByEmail]
    Find -- USER_NOT_EXIST --> Placeholder{Placeholder address?}
    Placeholder -- Yes --> R422b([422 EMAIL_DOMAIN_UNSUPPORTED 17])
    Placeholder -- No --> CreateUser[UserClient.createUser email, name, acceptedDocuments]
    CreateUser -- version not published --> R422c([422 LEGAL_DOCUMENT_VERSION_UNKNOWN 100003])
    CreateUser -- version in effect not accepted --> R422d([422 LEGAL_DOCUMENTS_NOT_ACCEPTED 100004])
    Find -- found --> Tx[[Begin transaction]]
    CreateUser -- ok userId --> Tx
    Tx --> Lock[AccountDataSource.lockAccountOfUser userId]
    Lock -- no account --> Auth[AccountDataSource.createAuthorization userId, random passkey handle] --> Device
    Lock -- locked --> Device[DeviceDataSource.insertDevice authId uuid name language]
    Device -- new device row --> Created[eventProducer.send AuthEvent.DeviceCreated]
    Device -- device already exists --> Lang[DeviceDataSource.updateLanguage] --> LangEvt[eventProducer.send AuthEvent.DeviceLanguageUpdated]
    Created --> Token[GenerateAuthToken InitialAuthentication]
    LangEvt --> Token
    Token --> End[[Commit transaction]] --> R200([200 AuthTokens])
```

**Consumed by:** `AuthEvent.DeviceCreated` → [notifications: mirror the new
device](../notifications/on-device-created.md). `AuthEvent.DeviceLanguageUpdated`
→ [notifications: update the device's locale](../notifications/on-device-language-updated.md).
