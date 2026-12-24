# Finish an account recovery

`POST /api/auth/recovery/finish` → `FinishAccountRecovery`

Verifies the new passkey made with the
[recovery challenge](get-account-recovery-challenge.md), adds it to the
account, and signs this device in like [Verify sign-in](sign-in.md)
(`cookieSession` included). The earlier passkeys stay, the limit of 10 doesn't
apply, and the other devices stay signed in: the person may find the old device
again, and removing it would lock out the real owner if someone else got
through.

One opening is one recovery. The account row is locked first, and the finish
goes on only while `recovery_allowed_until` is in the future and is the same
value the challenge was issued under. Clearing it commits with the passkey, so
a second finish, simultaneous or later, is refused, and a failed one leaves
recovery open. A recovery that staff opened again needs a new code.

```mermaid
flowchart TD
    Start([POST /api/auth/recovery/finish<br/>body AccountRecoveryFinishRequest]) --> Attempt{AccountRecoveryDataSource.getAttempt requestId}
    Attempt -- none, expired or a challenge of another flow --> R422a([422 CHALLENGE_WINDOW_EXPIRED 6])
    Attempt -- found --> Verify[FinishPasskeyRegistration.verifyRequest - before the transaction]
    Verify -- expired or already taken challenge --> R422a
    Verify -- malformed, signature, challenge or origin invalid --> R422b([422 VERIFICATION_FAILED 4])
    Verify -- ok passkey --> Tx[[Begin transaction]]
    Tx --> Lock[AccountDataSource.getAuthRecordByIdForUpdate authId - first statement]
    Lock --> Open{Account exists, recovery open now<br/>and the same opening as the attempt?}
    Open -- No --> R422c([422 ACCOUNT_RECOVERY_NOT_OPEN 31])
    Open -- Yes --> Attach[FinishPasskeyRegistration.attachOwner authId passkey]
    Attach --> Close[AccountDataSource.closeRecovery authId - recovery_allowed_until = null]
    Close --> Evt[eventProducer.send AuthEvent.AccountRecovered userId]
    Evt --> Device[DeviceSignIn.signIn - insert the device or update its language<br/>eventProducer.send DeviceCreated or DeviceLanguageUpdated]
    Device --> Token[GenerateAuthToken InitialAuthentication]
    Token --> Cookie{cookieSession?}
    Cookie -- No --> R200([200 AuthTokens])
    Cookie -- Yes --> R200c([200 AuthTokens without refreshToken + Set-Cookie refresh token])
```

**Consumed by:** `AuthEvent.AccountRecovered` → [notifications: tell the user
access was restored](../notifications/on-account-recovered.md).
`AuthEvent.DeviceCreated` →
[notifications: mirror the new device](../notifications/on-device-created.md).
`AuthEvent.DeviceLanguageUpdated` → [notifications: update the device's
locale](../notifications/on-device-language-updated.md).
