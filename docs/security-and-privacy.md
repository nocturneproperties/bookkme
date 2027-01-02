# Security and privacy

- [Security](#security)
- [Privacy and GDPR](#privacy-and-gdpr)

## Security

**Sign-in**

- **No passwords.** Accounts sign in with passkeys (WebAuthn), so there is no password to steal, reuse or phish.
- **Telegram sign-in checked against Telegram's signature.** Only Mini App data signed by Telegram for your bot and less than an hour old signs a user in. Checking it needs no bot token; the token is only used to send notifications and never appears in the logs.
- **Verified email.** An account is created only after its owner enters a 6-digit code sent to the address, and the address changes only through a code sent to the new one. Accounts created through Telegram have a placeholder address that is never emailed, and nobody can sign up with or switch to an address on that placeholder domain. Codes expire after 10 minutes, allow a limited number of attempts and resends, and are stored only as keyed hashes.
- **Short-lived tokens.** Access tokens live 5 minutes. Refresh tokens belong to one device and are replaced on every use; an old refresh token that comes back signs its device out and raises a metric for alerts.
- **No tokens in browser storage.** The web app outside Telegram keeps its refresh token in a cookie that page scripts can't read, sent only over HTTPS, only to the refresh route of the web app's own address, and never by another site. Its local cache is encrypted with a key that the server hands to each signed-in browser and deletes when that browser signs out, so a copy of the browser's storage can't be opened afterwards. The server stores that key encrypted with the same master key that protects personal data, so a database copy alone can't open it either.
- **No notifications after sign-out.** Signing out, or being signed out by a reused refresh token, removes the device's push token, so a shared or handed-over phone stops showing the previous user's notifications. The app sends its token again after the next sign-in. The app can also remove its push token itself, for example when the user turns notifications off on the phone. A session that just runs out, after 7 days without opening the app, keeps its push token until the device is removed 30 days after its last sign-in, so sign out before handing a phone over.
- **Rotating signing keys.** Token signing keys rotate daily and are published as a JWKS, so old keys stop being trusted on their own. The private keys are stored encrypted. Every token type has its own audience, so one kind of token cannot be used as another.
- **Confirmation for sensitive actions.** Deleting an account, deleting a client and exporting data each need a fresh passkey confirmation, not only a signed-in session.

**Access control**

- **Fine-grained permissions.** The owner gives each staff member separate view, edit and delete rights per area, and can take a staff member's rights away at once. Suspending a staff member, which also hides them from clients, waits until their upcoming bookings are moved to someone else. Every request is checked on the server.
- **No probing.** A resource the caller may not see answers 404, the same as one that does not exist, so its existence is not revealed.
- **Business boundaries.** Every write is limited to the business the caller's permission was checked against, so an id from another business does nothing.
- **Server-side data.** Prices, durations, names and contact details are looked up on the server from their ids, never taken from what the app sends.
- **Uploaded logos are re-encoded.** A business logo must be a small square PNG or JPEG, and the server stores a fresh copy of its pixels only, without the file's metadata such as a photo's location. Logos are public: anyone who knows a business's id can download its logo.

**Abuse and replay protection**

- **Idempotency keys** on requests, so a retried request never takes effect twice. A key belongs to the signed-in user who sent it, and a stored answer is returned only to them, after their sign-in is checked, and only for the same request body. Answers of public routes, such as sign-in, are never stored.
- **Single-use tokens** that are claimed atomically, so two concurrent requests cannot both use one.
- **Account recovery only after a check by staff.** Someone who lost every passkey gets back in with a code sent to the account's own address, and only while an operator has opened recovery for that account. It works once per opening, keeps the existing passkeys and signed-in devices, so nobody can lock the owner out with it, and is announced by email and push ([how to open it](email-verification.md#account-recovery)).
- **Rate limits** in the nginx configuration for sending and checking email codes, passkey sign-in, business link lookups, business logo downloads and creating demo accounts.
- **Creation limits** on staff, clients, services, businesses, pending booking requests, saved businesses and passkeys, so one account can't fill the database (see [Creation limits](configuration.md#creation-limits)).

**Network**

- **Only five route prefixes are public:** `/api/auth`, `/api/user`, `/api/business`, `/api/appointments` and `/api/notifications`. Everything else the server answers, the calls between its services under `/api/internal`, the metrics on `/metrics` and Swagger UI included, needs no sign-in and is meant for the private network only. The reverse proxy must forward nothing else, and the server's own port must never be open to the internet. `deployment/selfhost/nginx.conf` does this.
- The database refuses unencrypted connections, and the server verifies its certificate.
- Database tables, logs and temporary files are encrypted at rest.

The self-hosting setup in `deployment/selfhost` does all of the above and publishes only the reverse proxy's ports. Our own production setup in `cli/deployment/prod` and `cli/deployment/ansible` adds:

- The database and cache are reachable only from a private network, not from the reverse proxy or the internet, and traffic between hosts is encrypted.
- Backups are encrypted with a public key before they leave the server, and kept for 30 days. The per-person encryption keys are left out of them and backed up separately every 5 minutes, kept for 7 days.
- Only listed SSH keys can log in to the servers. Each belongs to one operator, and a key for daily operations gets no shell and no root access. What such a key changes on an account or a feature flag, publishes as a legal document version or asks the server to replay is recorded with the operator's name and the request number, and can't be done without that record.
- The server's logs are kept for 14 days. They name users and devices by id only, never by name, email, phone or token, and leave out the text of database errors, which can quote stored data. A key for daily operations can read only the lines of one request or job at a time, by its id.
- Secrets are kept in an encrypted Ansible vault, and the files a deploy writes from it are deleted from the server right after. Every encryption key, the email code secret and the app's mail, Telegram, Firebase, App Store and Google Play credentials are passed as Docker secrets, which Docker never writes to a disk in plain text. The passwords of the database and the cache, which work only inside the private network, and the credentials of the services around the app, such as the dashboards and the certificate renewal, are passed as environment variables, which Docker keeps on the server's disk, readable only by `root`.
- Alerts for signs of misuse: sign-in and email code abuse, reused refresh tokens, probing of other businesses' data, unusual export and response volumes, failed database and cache logins, admin panel logins, SSH logins with full access (`root`), and deleted backups.

Found a vulnerability? See [Support](../README.md#support) for how to report it privately.

## Privacy and GDPR

BookkMe is built to help whoever runs it meet the GDPR. It handles personal data with these tools:

- **Right of access and portability.** Users can export all their personal data from every service, after confirming with their passkey.
- **Right to erasure.** Deleting an account erases the user's data in every service, cancels their upcoming appointments and removes their personal details from the appointment history. The erasure runs 7 days after the request: the account keeps working until then, the user is told at once and reminded 2 days and 1 day before, and can cancel in the app. An erasure an operator starts for someone who can't use the app waits the same 7 days, unless there is a reason to erase at once. A business can delete any of its clients in the same way.
- **Right to rectification.** When a business corrects a client's name, phone or email, or a user changes their own profile, every copy kept with their appointments and booking requests is corrected too, past ones included, while what happened at each visit stays as recorded.
- **Storage limitation.** An account unused for 3 years is deleted after three warnings by email (on Telegram for an account created through Telegram with no real address). A demo account that was not kept is deleted 7 days after its 14 days end. Each business sets how long it keeps inactive clients (12 to 120 months, 36 by default), and older ones are deleted automatically. Booking requests are deleted 60 days after their time slot, and failed events after 30 days.
- **Encryption per person.** Each person's data is encrypted with a key of their own: profiles, client and staff details, appointment snapshots and notes, stored events and data exports. Erasing a person deletes their key, so every copy of their data left in the database or in a backup can no longer be read once the backups of that key have expired. The keys live in their own schemas (`<service>_short_retention`), which never enter the binary log in our production setup, so they can be backed up on a shorter schedule than the data (we keep them 7 days). Back them up: without its key, a person's data cannot be recovered.
- **Erasure survives backups.** Every erasure is recorded, and our production restore runs the erasures made since the backup again and deletes the keys erased since then, so a deleted person does not come back. If you restore a plain database dump, erase again whoever was deleted after it was made.
- **Recorded acceptance.** The server records which version of the privacy policy, the terms and, for people who run a business, the data processing agreement each user accepted, and refuses to create a business until all current versions are accepted.
- **Data minimisation.** Staff see only what their permissions allow, clients see a staff member's name, services and working hours but never their contact details or permissions, and notification emails go only to verified addresses, never to the placeholder of an account created through Telegram. Analytics are sent to the app without client names, and the onboarding report holds only totals.
- **Policy templates.** `docs/legal/template` contains a draft privacy policy and terms of service for a business running its own copy, in English, Polish and Ukrainian.

The software alone does not make a deployment compliant. When you self-host BookkMe, your business is the data controller: you decide the legal basis, publish your own privacy policy and terms (the templates are drafts that need review for your country), sign data processing agreements with your providers (such as your hosting, email, push notification and Telegram providers), and answer requests from the people whose data you hold. [`legal/README.md`](legal/README.md) lists what to complete before publishing, and [`legal-documents.md`](legal-documents.md) explains how a version is published.
