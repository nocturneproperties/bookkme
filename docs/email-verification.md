# Email verification

Every email address BookkMe stores was proven by a 6-digit code sent to it.
Sign-up redeems a code before the account exists, and the address changes
afterwards only through a code sent to the new one, so nothing downstream
checks whether an address is verified. The one exception is an account
created by Telegram Mini App sign-in, whose address is the placeholder
`<telegram user id>@telegramundeliverable.org` (`PlaceholderEmail`): nothing is
ever sent to it, and the user can replace it through an email change. Sign-up
and email change refuse that domain and its subdomains with `EMAIL_DOMAIN_UNSUPPORTED` (17)
before looking the address up or sending anything, so a placeholder can't be
registered or switched to, and its existence is never revealed through `EMAIL_EXIST`. A business client is linked to an
account by that email alone (`docs/agents/domain-rules.md`). Scope and
decisions: issues #146 and #147.

## Codes (`library/email`)

`emailModule(Scope)` binds the code machinery and the sender for a service;
only auth uses it today. The state lives in the cache (Valkey in prod),
never in a database.

| Limit | Value | Error |
|---|---|---|
| Code length | 6 digits | |
| Code lifetime | 10 minutes | `EMAIL_CODE_EXPIRED` (910002) |
| Resend cooldown, per address | 60 seconds | 429 `EMAIL_CODE_RESEND_TOO_SOON` (910004) |
| Sends per address | 5 an hour | 429 `EMAIL_CODE_RESEND_TOO_SOON` (910004) |
| Wrong codes per verification | 5; the sixth try ends it | `EMAIL_CODE_ATTEMPTS_EXCEEDED` (910003) |
| The mail API refuses the address | | `EMAIL_UNDELIVERABLE` (910005) |
| Wrong code | | `EMAIL_CODE_INVALID` (910001) |

All errors are 422 unless marked 429.

- **Issue** (`EmailCodeIssuer.issue(email, purpose, ownerId, render)`)
  claims the address's cooldown, counts the send, stores the session
  (owner, address, purpose, the code's HMAC) under a new `verificationId`,
  mails the code and only then makes it the owner's newest code. A failed
  send releases the cooldown, keeps the previous code working, and leaves
  the hourly count spent. `EmailCodeIssuer.prepare(email, purpose)` does the
  same without sending, for a caller that must not reveal whether an email
  goes out. It returns `EmailVerificationStarted`
  (`verificationId`, `expiresAt`, `resendAvailableAt`).
- **Redeem** (`EmailCodeRedeemer.redeem(verificationId, code, ownerId) { verified -> … }`)
  accepts only the owner's newest code, counts the attempt, compares the
  HMAC, claims a single-use `:redeemed` key and runs the block with
  `VerifiedEmail(email, purpose)`. If the block fails or is cancelled the key
  is released, so the same code can be tried again within its lifetime. Two
  concurrent redeems of the right code: the loser gets
  `EMAIL_CODE_EXPIRED`.
- **Secrets.** Codes and the per-address cache keys are HMAC-SHA256 under
  `APPLICATION_EMAIL_CODE_SECRET` (`EmailCodeHasher`), so a cache dump
  reveals neither codes nor addresses. Rotating the secret only invalidates
  codes still pending.

| Cache key | Holds | Lives |
|---|---|---|
| `email-verification:<verificationId>` | the session | 10 minutes |
| `email-verification:<verificationId>:attempts` | redeem attempts | 10 minutes |
| `email-verification:<verificationId>:redeemed` | single-use claim | 10 minutes |
| `email-verification:latest:<ownerId>` | the owner's newest `verificationId` | 10 minutes |
| `email-verification:cooldown:<address HMAC>` | resend cooldown | 60 seconds |
| `email-verification:sent:<address HMAC>` | sends this hour | 1 hour from the first |

## Sign-up

1. `POST /api/auth/passkey/sign_up/challenge` (`StartRegistration`) rejects
   a malformed or taken address, starts the passkey registration and issues
   a `sign-up` code owned by the challenge's `requestId`. The response
   carries both (`SignUpChallengeResponse.emailVerification`, field 6). The
   passkey challenge lives 10 minutes, as long as the code. Calling it
   again resends.
2. `POST /api/auth/sign_up` (`FinishRegistration`) redeems
   `verificationId` (6) and `emailCode` (7) first, so a mistyped code does
   not spend the passkey challenge, then verifies the passkey and creates
   the user with the redeemed address. `userInfo.email` is ignored.

Diagrams: [sign-up challenge](operations/authorization/sign-up-challenge.md),
[sign-up](operations/authorization/sign-up.md).

## Email change

1. `POST /api/auth/email` (`StartEmailChange`, `EmailChangeRequest`) rejects
   a malformed or taken address and issues an `email-change` code owned by
   the caller.
2. `POST /api/auth/email/confirm` (`ConfirmEmailChange`, `EmailConfirmation`)
   redeems it and calls user's internal `POST /api/internal/user/{id}/email`
   (`ChangeUserEmail`), which with the demo upgrade's
   `POST /api/internal/user/{id}/demo_upgrade` (`UpgradeDemoProfile`) is the
   only writer of an email after sign-up. An
   address taken in the meantime is `EMAIL_EXIST` (1), and the code can be
   used again for another try.
3. User publishes `UserEvent.Updated`; business merges the user's clients by
   the new email ([on user updated](operations/business/on-user-updated.md)).

`PATCH /api/user/me` never changes the email: a different one is 422
`EMAIL_CHANGE_REQUIRES_VERIFICATION` (100006).

Diagrams: [start](operations/authorization/start-email-change.md),
[confirm](operations/authorization/confirm-email-change.md),
[internal write](operations/user/change-user-email-internal.md).

## Account recovery

For a person who lost every passkey but still reads the account's mailbox.
Staff check who is asking, then open recovery for that one account; there is no
admin route for it, only the column `authorization.authentication.recovery_allowed_until`
(null, or the moment recovery closes).

1. `POST /api/auth/recovery/start` (`StartAccountRecovery`) answers every
   well-formed address the same, and emails an `account-recovery` code in the
   background only when recovery is open for its account. The code comes from
   `EmailCodeIssuer.prepare`, which claims the cooldown, counts the send and
   stores the session like `issue`, but sends nothing; its owner is the
   `verificationId` itself, since nobody is signed in.
2. `POST /api/auth/recovery/challenge` (`GetAccountRecoveryChallenge`) redeems
   the code and returns the options for a new passkey under the account's own
   user handle.
3. `POST /api/auth/recovery/finish` (`FinishAccountRecovery`) verifies the
   passkey and, in one transaction under the account's row lock, adds it to the
   account, sets `recovery_allowed_until` back to null and signs this device
   in. The earlier passkeys stay, also when there are already 10, and the other
   devices stay signed in. The user is told by email and push.

One opening is one recovery: afterwards a new start sends nothing, and what was
issued before is refused, also when staff open it again: a code like a wrong
one, a challenge with `ACCOUNT_RECOVERY_NOT_OPEN` (31). Demo accounts and accounts with only a Telegram
placeholder address can't be recovered this way.

### Opening it

Emails are encrypted, so the account is found by the keyed hash of its
address.

**BookkMe's prod:** `bookkme prod recovery open`, described in the
[operator guide](operator-guide.md#let-someone-back-into-their-account).

**Self-hosted:** a script asks for the address, so it doesn't end up in the
shell history, and prints the statements to check the account, open recovery
for 48 hours and close it early (`--hours 24` for another duration). In the
folder with your `.env`, run
`APPLICATION_BLIND_INDEX_KEY=$(sed -n 's/^APPLICATION_BLIND_INDEX_KEY=//p' .env) python3 <repository>/deployment/ansible/scripts/account-recovery-sql.py`.

Run the statements as root in the database, the `SELECT` first. The user can
start as soon as the `UPDATE` is committed. In BookkMe's prod, `recovery_allowed_until`
can also still be set in NocoDB, which isn't recorded, through the
`authorization` source that logs in as `nocodb_writer`, which may change only
that column of the row. The time is UTC. Clear the field to close recovery.

Version 0.24.0 moved prod's passkeys to another domain, so its migration opened
recovery for 7 days for every account that had a passkey and isn't a demo, and
marked those accounts `recovery_notice = 'WAITING'`.
Close it for everyone with
`UPDATE authorization.authentication SET recovery_allowed_until = NULL;`.

### Telling people about it

Once the app version with the new passkey domain is in the stores, one command
tells everyone from that migration who hasn't recovered yet to update the app,
by email and push, and restarts their 7 days:

- **BookkMe's prod:** `bookkme prod recovery announce`, described in the
  [operator guide](operator-guide.md#tell-people-to-update-the-app).
- **Self-hosted, only if your passkey domain changed:** in the folder with your `.env`,
  `docker compose exec -T database sh -c 'mariadb -uroot -p"$MARIADB_ROOT_PASSWORD"' < <repository>/deployment/ansible/scripts/announce-recovery.sql`.

The command only turns `WAITING` into `REQUESTED`. The job
`auth-announceAccountRecovery` picks those accounts up, at most 100 every 5
minutes, and in one transaction per account opens recovery for 7 days from
then, sets `DONE` and sends `AuthEvent.AccountRecoveryOpened`, so the date in
the notice is always the real end. It works after the first 7 days ran out too.
A finished recovery sets `DONE` as well, so nobody is told twice, or told after
they recovered. Accounts whose recovery is closed are skipped, and an account
with only a Telegram placeholder address gets no notice, since it can't receive
the code. A recovery someone is in the middle of when their 7 days restart has
to be started again.

Diagrams: [start](operations/authorization/start-account-recovery.md),
[challenge](operations/authorization/get-account-recovery-challenge.md),
[finish](operations/authorization/finish-account-recovery.md),
[notice](operations/notifications/on-account-recovery-opened.md).

## Adding a new use

A new path that stores an address issues a code with its own purpose in
`EmailPurpose`, redeems it, checks `verified.purpose` inside the block and
does the write there. Never send an email inside
`transactionManager.transaction { }`. Test it against `EmailTestMailbox`
(`testFixtures(projects.library.email.impl)`), not a mocked issuer or
redeemer. The rules are in `docs/agents/security.md`.

## Operating it

- **Settings.** Auth (the monolith in prod) needs
  `APPLICATION_HOSTINGER_MAIL_TOKEN`, `APPLICATION_HOSTINGER_MAILBOX_ID`,
  `APPLICATION_EMAIL_SENDER_NAME` and `APPLICATION_EMAIL_CODE_SECRET` (at
  least 32 bytes), or every sign-up and email change fails with 500. Prod
  reads them from `vault_hostinger_mail_token`, `vault_hostinger_mailbox_id`,
  the fixed name `BookkMe` and `vault_email_code_secret`.
- **Hostinger Mail API.** Sent with `POST /api/v1/mailboxes/{mailboxId}/send`
  from the mailbox's own address, under the sender name. A 422
  `ERR_VALIDATION_FAILED` naming the `to` field becomes
  `EMAIL_UNDELIVERABLE`; 429, 5xx, timeouts and connection errors are
  retried twice, and any other refusal is a 500. The API accepts a message
  before delivering it, so a bounce after that isn't reported to the app
  and lands in the mailbox instead. Hostinger saves a copy of every sent
  email, codes and notifications included, in the mailbox's `INBOX.Sent`;
  the weekly job `auth-deleteExpiredSentEmails` deletes them after 5 years.
- **Dev.** The token `development_token` binds `LoggingEmailSender`: nothing
  is sent and each email, code included, is logged at INFO. The prod deploy
  refuses this token and `CHANGE_ME`.
- **Rate limits.** Prod nginx adds per-IP limits on code sends and checks on
  top of the per-address ones above (`deployment/AGENTS.md`); beyond them it
  answers 429 with an HTML body.
- **Emails** are rendered by `AuthEmails` from
  `i18n/auth_emails*.properties` in the `Accept-Language` language.
