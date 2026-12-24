# Request an account recovery code

`POST /api/auth/recovery/start` → `StartAccountRecovery`

A person who lost every passkey asks to get back into their account. The code
is emailed only while staff have opened recovery for it
(`authentication.recovery_allowed_until` in the future, see
[Account recovery](../../email-verification.md#account-recovery)).

Nobody can learn from this route whether an account exists or its recovery is
open: the code is prepared, the cooldown claimed and the send counted for every
well-formed address, and the answer goes out before the account is looked up.
The lookup and the email happen in the background, a failed send is only
logged (without the address), and it never releases the cooldown. The code goes
to the address stored in the account, not to the one typed.

```mermaid
flowchart TD
    Start([POST /api/auth/recovery/start<br/>body AccountRecoveryStartRequest email<br/>Accept-Language picks the email's language]) --> EmailFormat{EmailValidator.isValid email?}
    EmailFormat -- No --> R422a([422 INVALID_EMAIL_FORMAT 2])
    EmailFormat -- Yes --> Placeholder{PlaceholderEmail.isPlaceholder email?}
    Placeholder -- Yes --> R422b([422 EMAIL_DOMAIN_UNSUPPORTED 17])
    Placeholder -- No --> Prepare[EmailCodeIssuer.prepare email purpose=account-recovery<br/>owner = the new verificationId, nothing sent]
    Prepare -- code asked for this address in the last 60 s,<br/>or 5 times this hour --> R429([429 EMAIL_CODE_RESEND_TOO_SOON 910004])
    Prepare -- prepared --> Launch[RecoveryCodeDelivery.sendInBackground]
    Launch --> R200([200 EmailVerificationStarted])
    Launch -. background .-> User[UserClient.getUserByEmail email]
    User -- 404 --> Nothing([Nothing is sent])
    User -- found --> Account[AccountDataSource.getAuthRecordByUserId - own transaction]
    Account --> Open{Authentication.isRecoveryOpenAt now?<br/>recovery_allowed_until in the future, not a demo}
    Open -- No --> Nothing
    Open -- Yes --> Remember[AccountRecoveryDataSource.saveAttempt verificationId authId allowedUntil<br/>the opening this code belongs to]
    Remember --> Send[EmailSender.send AuthEmails.accountRecoveryCode to the stored address]
    User -- other error --> Log([Logged without the address])
    Send -- fails --> Log
```
