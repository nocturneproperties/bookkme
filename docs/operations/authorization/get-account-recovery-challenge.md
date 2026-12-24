# Get the passkey challenge of a recovery

`POST /api/auth/recovery/challenge` → `GetAccountRecoveryChallenge`

Exchanges the code from [Request an account recovery code](start-account-recovery.md)
for the options to create a new passkey under the account's existing user
handle. Whoever has no right code for an open recovery learns nothing: a code
for an unknown account, a closed recovery, an earlier opening or another purpose
is answered like a wrong one and counts against the same attempts.

The challenge is stored with the account and the `recovery_allowed_until` it was
issued under (`AccountRecoveryAttempt`, cache key `account-recovery:<requestId>`,
10 minutes), which [the finish](finish-account-recovery.md) compares with the
locked row.

```mermaid
flowchart TD
    Start([POST /api/auth/recovery/challenge<br/>body EmailConfirmation verificationId code]) --> Redeem[EmailCodeRedeemer.redeem verificationId code ownerId=verificationId]
    Redeem -- wrong code --> R422a([422 EMAIL_CODE_INVALID 910001])
    Redeem -- expired, already used or issued by another flow --> R422b([422 EMAIL_CODE_EXPIRED 910002])
    Redeem -- sixth attempt --> R422c([422 EMAIL_CODE_ATTEMPTS_EXCEEDED 910003])
    Redeem -- right code --> Purpose{verified.purpose = account-recovery?}
    Purpose -- No --> R422a
    Purpose -- Yes --> Opening{AccountRecoveryDataSource.getAttempt verificationId}
    Opening -- none --> R422a
    Opening -- found --> Account{RecoverableAccounts.findByEmail<br/>account exists and the same opening is still open?}
    Account -- No --> R422a
    Account -- user service error --> RErr([Propagated, the code can be used again])
    Account -- Yes --> Challenge[StartPasskeyRegistration account.uuid, user's name]
    Challenge -- fails --> R422d([422 UNABLE_TO_GENERATE_REGISTRATION_CHALLENGE 10])
    Challenge -- ok --> Remember[AccountRecoveryDataSource.saveAttempt requestId authId allowedUntil]
    Remember --> R200([200 RegistrationChallengeResponse])
```
