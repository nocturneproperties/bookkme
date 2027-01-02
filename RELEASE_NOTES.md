# Release notes

## 0.27.0

Changes since `monolith/0.26.0`. Ties an idempotency key to the signed-in user and the request body, stops events from being lost when the monolith stops or Kafka is briefly unreachable, and gives every request and job a trace id.

### Clients

- On signed-in routes a stored response for an `Idempotency-Key` is returned only to the user who sent the request, and only with a valid access token; with an expired one the answer is 401, so refresh the token and retry with the same key.
- The same `Idempotency-Key` with another request body answers 422 `IDEMPOTENCY_KEY_REUSED` (920001); use a new key for every new request.
- Public routes, such as sign-in, sign-up and token refresh, ignore `Idempotency-Key`.
- A 5xx answer is no longer stored, so a retry with the same key runs the request again.
- A key whose request was cut off, for example by a server restart, answers 409 for at most 3 minutes instead of 5.
- A replayed response keeps its `Content-Type`: ProtoBuf no longer comes back as the malformed `application/protobuf/protobuf`, which Ktor clients refused to read, and text no longer as `application/json`.

- Every answer carries its trace id in the `X-Trace-Id` header; put it into bug reports, since it finds everything the request caused in the logs.

### Operators

- Every log line names its trace (`[trace=<id> <step> <cause>]`), which follows a request or scheduled job through internal calls, events, retries, parking and replay (new `trace` column on `outbox_event` and `exhausted_event`, same migrations as the retries below); `bookkme prod trace <id>` (0.3.0) or the new Grafana dashboard `Trace` shows it.
- The request log line ends with who sent it (`by user:<id>`, `anonymous` or `internal:<service>`), so adjust anything that parses it.
- The message of a database error is left out of the logs, because it can quote stored values.
- New gauge `outbox_oldest_event_age_seconds{service}` and alert `OutboxStuck`, when an event has waited more than 10 minutes to be handled or parked.
- New service `billing`, a base for subscriptions, with its own schema `billing` (migration V1) and `APPLICATION_BILLING_SERVICE_HOSTNAME`, which the `user` service needs to build personal data exports.
- New public route `GET /api/billing/plans`: the subscription tiers with their benefits and store product ids.
- New route `GET /api/billing/subscription`: the owner's subscription, what it gives and the `purchaseAccountId` to buy with; a demo account gets `BILLING_DEMO_RESTRICTED` (500001).
- New event `billing.entitlement_changed` and daily jobs `billing-checkOverdueSubscriptions`, which asks the stores about subscriptions whose period ended, whose failed payment is still retried or whose purchase is not acknowledged yet, and `billing-announceEndedEntitlements`, which sends the event when access runs out; all idle until a store is connected.
- The personal data export has a new section `billing` with the user's subscriptions; deploy a standalone `billing` before `user`, or exports fail until it answers.
- Deleting an account deletes its billing data but doesn't cancel the subscription in the store; a new account can restore it once the old one is erased.
- New daily job `billing-deleteExpiredTombstones`: billing remembers deleted users for 60 days in `deleted_user`.
- The feature flag `booking_subscription` is replaced by billing's `subscription_required`, off by default and listed by the new public route `GET /api/billing/flags`; `GET /api/appointments/flags` stays and is empty (migration: appointments V20). Leave the flag off until a store is connected, or owners would need a subscription nobody can buy.
- New route `POST /api/billing/app-store/purchases`: the iOS app sends the transaction StoreKit signed, gets the same answer as `GET /api/billing/subscription` and finishes the transaction only after a 200.
- It answers `BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT` (500002), `BILLING_PURCHASE_NOT_FOUND` (500003), `BILLING_PURCHASE_INVALID` (500005), `BILLING_PRODUCT_UNKNOWN` (500006) or, with status 503, `BILLING_STORE_UNAVAILABLE` (500004), also while the App Store isn't set up.
- New route `POST /api/billing/google-play/purchases`: the Android app sends the purchase token and gets the same answers, without `BILLING_PURCHASE_INVALID` but with `BILLING_PURCHASE_PENDING` (500008) while the payment is pending; send the token again once it is paid. The server acknowledges the purchase, so the app must not.
- New public route `POST /api/billing/app-store/notifications`, called only by Apple: set it as the production and the sandbox URL for version 2 notifications in App Store Connect.
- New public route `POST /api/billing/google-play/notifications`, called only by Google: make it the push endpoint of a Pub/Sub subscription that signs in as the Google Play service account with the Android package name as the audience.
- New optional settings `APPLICATION_APP_STORE_BUNDLE_ID`, `_APP_ID`, `_KEY_ID`, `_ISSUER_ID` and `_PRIVATE_KEY` (or the secret file `app_store_private_key`) connect the App Store; set all five or none, as the server doesn't start with only some (`docs/app-store.md`).
- New optional settings `APPLICATION_GOOGLE_PLAY_PACKAGE_NAME` and `APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT` (or the secret file `google_play_service_account`) connect Google Play; set both or none, as the server doesn't start with only one (`docs/google-play.md`).
- New optional setting `APPLICATION_STORE_PRODUCT_SUFFIX` for test apps with their own products in both stores, such as `_dev`; `GET /api/billing/plans` then lists those ids. Leave it unset in production.
- Standalone `billing` is deployed with the new `ext/billing-extension.yml`, which needs the secrets `app_store_private_key` and `google_play_service_account`; an empty line in one means that store is off.
- A self-hosted copy that connects the App Store or Google Play takes the new `compose.yml` and `nginx.conf` and adds that store's settings to its `.env`.
- The standalone `billing` service needs `APPLICATION_SUBJECT_MASTER_KEY` and `APPLICATION_BLIND_INDEX_KEY`, or their secret files, with the same values as the other services.
- **Before upgrading prod**, install `bookkme` 0.3.0 and run `bookkme prod deploy server <the running version>` once: it restarts the database with the grants on `billing` and `max_connections = 200`, and without them this version can't start.
- **Before upgrading a self-hosted copy**, and before its backup, run ``CREATE DATABASE IF NOT EXISTS `billing`; GRANT ALL PRIVILEGES ON `billing`.* TO 'bookkme'@'%';`` as the database's root user, then take the new `compose.yml`, `nginx.conf` and `backup.sh`; without the schema the new `backup.sh` fails and leaves an incomplete file.
- The server now keeps six connection pools, 60 connections by default and twice that while two copies overlap.
- **After upgrading**, apply the `monitoring`, `nginx`, `ssh` and `backup` parts of the infrastructure with `bookkme` 0.3.0; apply `backup` only then, since the nightly dump fails while the schema `billing` is missing.
- A scheduled job that fails on a database or domain error is now logged as `Scheduled job '<name>' failed` and runs again at its next interval, instead of stopping until the server restarts.
- `http_server_response_size_bytes` counts replayed idempotent responses under their route instead of `route="unrouted"`.
- Monolith: events waiting in memory are no longer lost by a crash or deploy; an event leaves `outbox_event` only after every service handled or parked it, and the next start delivers the rest within about 2 minutes.
- A slow or hanging event handler no longer holds a database connection or stops other events of its service (`taken_until` on `outbox_event` and `exhausted_event`, same migrations as the retries below).
- Monolith: an event that can be neither handled nor parked stays in `outbox_event`, is tried again and logs `Could neither handle nor park an event`.
- An event that fails its quick attempts is retried after 1, 4 and 16 minutes, so the `EventsExhausted` alert now comes about 25 minutes after the first failure instead of within a minute or two (migrations: authorization V9, user V10, business V27, appointments V20, notifications V11).
- Every event now carries the time it happened, and a late retry can no longer undo a newer change to permissions, a device, its language or a Telegram target, or bring back a deleted device (migrations: appointments V20, notifications V11).
- **Before upgrading**, look for parked `business.employee_permissions_changed` events (`bookkme prod events list`, or the SQL in `docs/exhausted-events.md`). If there are any, note the time and the affected business's permission changes, and save those employees' permissions again after the upgrade, since the replay on start can't tell whether an older change was already replaced.
- New daily job `notifications-deleteExpiredTombstones`: notifications remembers deleted devices (account and device id) for 60 days in `deleted_device`.
- A push now fails after 10 seconds without an answer from Firebase, the SDK's own retries included, instead of waiting forever, and all of a user's devices are pushed to at once.
- Separate services: an event whose retry can't be sent to Kafka or parked is now delivered again instead of being skipped, and logs `Could neither handle nor hand over an event`.
- An event a service can't decode is now parked in `exhausted_event`, raises `EventsExhausted` and logs `Cannot decode an event, parking it`; every start replays it, and it stays parked until a version can read it.
- Only an undecodable event with personal data stored before this version is still dropped, logged as `Dropped an undecodable event`.
- Separate services: an event Kafka rejects no longer holds up the others; it logs `Could not send outbox event` and is sent again about every 2 minutes until you fix the cause, such as a missing topic or permission.
- Separate services: slow or failing events no longer make Kafka deliver the same batch over and over; a service commits its progress at least once a minute, unless a single event takes longer.
- Separate services: a stopped service hands its Kafka partitions over at once, so events no longer wait up to 45 seconds after a restart.

## 0.26.0

Changes since `monolith/0.25.0`. Lets a business ask for some notice before an online booking and keeps personal data of failed events out of the logs.

### Clients

- `AppointmentSettings` has `minBookingNoticeMinutes` (field 14, 0 to 10080, default 0) and `AppointmentSettingsUpdate` takes it (field 9, null keeps the value); a value out of range, or longer than `maxBookingDaysAhead` days after the update, answers 422 `MIN_BOOKING_NOTICE_INVALID` (300047).
- `POST /api/appointments/request` starting sooner than the notice answers 422 `BOOKING_TOO_SOON` (300046), with automatic approval too; let the client pick another time.
- `POST /api/appointments/slots` leaves out starts inside the notice, and `BookingInfo` has `minBookingNoticeMinutes` (field 5) to explain why the nearest times are missing.
- `PUT /api/appointments/{id}` no longer answers `BUSINESS_DATE_NOT_ALLOWED` or `BUSINESS_TIME_NOT_ALLOWED` when the time, employee and services stay the same, so staff can edit the note of an appointment on a later added day off.

### Operators

- **Migration:** appointments `V19` (`appointment_settings.min_booking_notice_minutes`, 0 for every business); it can't fail on existing data.
- The log line `Error while processing event for topic` no longer prints the event or the error's message, only the topic, the `idempotencyKey` and the error types; logs written by earlier versions can still hold names, emails and phones until they expire.

## 0.25.0

Changes since `monolith/0.24.0`. Lets a business suspend a client from booking online, BookkMe announce a legal document version before it takes effect, and operators turn features on and off while the server runs.

### Clients

- `ClientRemote` has `suspendedAt` (field 10, null when not suspended) and `ClientUpdateModel` takes `suspended` (field 8, null keeps the value); `PATCH /api/business/{businessId}/clients/{id}` sets and clears it with the clients update grant, for clients with and without an account.
- `POST /api/appointments/request` from a suspended client answers 422 `BUSINESS_CLIENT_SUSPENDED` (200079), with automatic approval too, and also for someone who signs up with a suspended client's email; staff can still book them, and their existing requests and appointments stay.
- New shown push `account.legal_document_announced` (key `legal_document:<document>`, data `document`, `version`, `url`), with email and Telegram forms; on tap, open `url`.
- New public route `GET /api/appointments/flags` returns the appointments service's feature flags meant for the apps (`FeatureFlagState` with `name` and `enabled`), the same for everyone; treat a missing flag as off and skip a name the app doesn't know. The first flag, `booking_subscription`, is off and nothing uses it yet.
- The personal and business data exports carry `suspendedAt` on client records (`ClientRecordExport` field 10).

### Operators

- **Migrations:** authorization `V8` (`authentication.deletion_request`), user `V9` (`legal_document_version.announced_at`, `change_en`, `change_uk` and `change_pl`, and the table `legal_document_notice`), business `V26` (`client.suspended_at`; `client.details_updated_at` is filled from `created_at` where empty and becomes `NOT NULL`), appointments `V18` (the table `feature_flag`) and notifications `V10` (`notification_email_targets.source_updated_at`, the same way); none can fail on existing data.
- Appointment and invitation events written before 0.22.0 can no longer be decoded, since the ids they lack are now required.
- Only the SSH keys listed under `vault_operators` in the vault can log in to the servers: add every key still needed (`make vault-update`, `make vault-edit`) before the next `make infra`, which stops without the list, then run `make infra tags=ssh,monitoring`.
- `make infra tags=ssh` also creates the schema `operations`, where `bookkme` will record changes to accounts; restore backups taken from then on only with this version's `backup-restore.sh`.
- The statement `account-recovery-sql.py` prints to close recovery early now also drops a pending "update the app" notice, which could open recovery again.
- New job `auth-handleRequestedDeletions` schedules an account's deletion in 7 days, or cancels one, within a minute after staff ask for it with `bookkme account erase` or `account keep`; the person gets the same notices as for a deletion in the app.
- New job `user-announceLegalDocuments` sends the notices staff request with `bookkme legal announce`, at most 12 every 10 minutes, about 1,700 emails a day, so a mail plan needs more than that; one whose email keeps failing is parked and raises `EventsExhausted`.
- NocoDB can no longer change anything: the database user `nocodb_writer` is dropped, and `bookkme recovery open` and `bookkme legal publish` replace the edits; the cap on running demos and a person's business limit now take SQL as root (`docs/configuration.md`).
- Feature flags in `appointments.feature_flag` turn a feature on or off for everyone without a restart, with `bookkme flag set` or, on a self-hosted copy, with SQL (`docs/configuration.md`).
- Prod passes the personal data keys, the email code secret and the mail and Telegram tokens as Docker secrets instead of environment variables; the variables still work for self-hosting, and `docs/configuration.md` lists the files.
- Passkeys work in the Android app installed from Google Play: `bookkme.com` lists the certificate Play signs it with, next to BookkMe's own, and the server accepts it.
- **`APPLICATION_PASSKEY_ORIGINS` is required** and lists every web address and Android certificate that may use passkeys; the server doesn't start without it, and it replaces `APPLICATION_SITE_DOMAIN_NAME` and `APPLICATION_PASSKEY_EXTRA_ORIGINS`.
- Prod no longer accepts passkeys from the dev and stage Android apps.
- `deployment/prod/microservice` matches the monolith again: current secrets, the right schemas and grants, TLS and MariaDB 11.8.3.
- **Dev only:** `rollout.sh` and `rollout-monolith.sh` stop at the first step that fails, leave the selected Docker context as it is and clean up only BookkMe's containers and images; `bookkme dev rollout` runs them.

### Upgrade

- Upgrade from 0.22.0 or later. Before deploying, `SELECT COUNT(*) FROM notifications.exhausted_event WHERE original_topic IN ('appointment.request_created', 'appointment.request_approved', 'appointment.request_rejected', 'appointment.cancelled', 'appointment.cancelled_for_deleted_client', 'business.employee_invitation_redeemed')` must return 0 for rows parked before the 0.22.0 deploy; replay or delete them first.
- With separate microservices, update business before appointments.
- Prod: deploy before `make infra tags=ssh`, since the account commands read the index key from the new app. Once 0.25.0 runs well, run `docker container prune` on the worker: the stopped 0.24.0 container still has the keys on the disk.
- Prod: the secret `monolith-mariadb-users-init-v9` restarts the database once on this deploy (a few seconds without database). Afterwards, delete the `user` and `authorization` sources that log in as `nocodb_writer` in NocoDB, then run `make vault-update`, which removes that user's password.
- To go back to 0.24.0, deploy it from the tag `monolith/0.24.0`; this version's deployment files refuse it. If the vault no longer has `vault_monolith_db_nocodb_writer_password`, run `make vault-update` from that tag first.
- Self-hosting: take the new `deployment/selfhost/compose.yml`, which sets `APPLICATION_PASSKEY_ORIGINS` to your domain; if you use a website on another domain or your own Android app, list everything in `.env` (`docs/configuration.md`). Without that file, set the variable yourself.
- Prod: run `make infra tags=nginx` and deploy 0.25.0 before publishing the Android app in Google Play, or passkeys fail in the Play version.
- Release an app version that suspends clients and explains `BUSINESS_CLIENT_SUSPENDED` (bookkme-client#312); older apps show a plain error.
- Release an app version that opens the link of the push `account.legal_document_announced` before announcing a version.
- Publish a new version of the BookkMe privacy policy and DPA, which now say that a business can stop taking online bookings from a client, and of the privacy policy and terms, where a deletion requested by email now takes effect 7 days after it is confirmed.

## 0.24.0

Changes since `monolith/0.23.0`. Keeps a deleted employee's upcoming appointments and pending requests for reassignment instead of cancelling them, tells the business about them, tells the client and both employees when an appointment is reassigned, tells the client when the business moves their appointment or changes its services, lets staff edit pending requests, read one request and list the pending requests an appointment blocks, moves all of an employee's upcoming bookings to another employee at once, tells the business when an employee asks to delete their account, hiding them from clients until then, refuses to suspend an employee who still has upcoming bookings, refuses to join a business while one's own account deletion is scheduled, lets the web app keep a browser session in a cookie with a per-device cache key, stops sending every push twice to a phone that got a new device id, stores a business logo, lets a business pause online booking and limit how far ahead clients book, lets employees follow the business hours, lets a business and its employees open single extra working days, tells staff which booking or working hours block a booking, gives every booking a seven-digit reference to quote and search by, lets people who lost their passkeys back into their account with an email code, and moves prod's API and passkeys to `app.bookkme.com` and `bookkme.com`.

### Clients

- When an employee deletes their account, their upcoming appointments and pending requests in a business they don't own are no longer cancelled or deleted: they stay scheduled or pending, and the client is not told.
- Such rows read with an empty employee name and `employee.erased` set; the app shows a scheduled appointment or pending request like that as needing an employee, and gives it to another employee with `PUT /api/appointments/{id}`.
- The owner and everyone allowed to update appointments get the new shown push `appointment.left_without_employee` (key `employee:<employeeId>`, data `businessId`, `employeeId`), with email and Telegram forms, under the business appointments switch; on tap, list that employee's appointments and requests with the `employeeId` history filter.
- An appointment left without an employee is never completed automatically and its employee gets no reminders; staff complete, mark or cancel it by hand, or it becomes `UNRESOLVED` 7 days after its end. Its client still gets their reminders.
- In a business the deleted user owns, their appointments are still cancelled and clients told, since the business is deleted with the account.
- Giving an appointment to another employee with `PUT /api/appointments/{id}` now tells the client (push `appointment.reassigned`), the new employee (push `appointment.assigned`) and the previous employee (push `appointment.unassigned`), all keyed `appointment:<appointmentId>` with data `appointmentId`, `businessId`; whoever made the change is not told.
- Moving an upcoming appointment to another time or changing its services with `PUT /api/appointments/{id}`, while keeping its employee, now tells the client with the new shown push `appointment.changed` (key `appointment:<appointmentId>`, data `appointmentId`, `businessId`), with email and Telegram forms, under the personal appointments switch; a note-only edit, an edit of a started or past appointment, and the client's own edit tell nobody.
- New route `PUT /api/appointments/request/{id}` (body `AppointmentRequestUpdate`) lets staff edit a pending request's date, employee and services, never its client or the client's note; it answers the same errors as `PUT /api/appointments/{id}`, plus `REQUEST_ALREADY_APPROVED` (300008) and `REQUEST_ALREADY_DECLINED` (300007).
- `AppointmentRequest` has `editedAt` (field 14), set when staff change a request's date, employee or services, by an edit or a bulk reassignment, and null until then; the app can show that the request was changed, and the personal and business data exports carry it too (`AppointmentRequestExport` field 14, `RequestExport` field 9).
- New route `GET /api/appointments/request/{id}` returns one request of the business in any status to staff with the appointments view grant, for refreshing its details or opening it from a push; others get 404.
- After an edit that changes the date, employee or services, the client gets the push `appointment.request_updated` (key `appointment_request:<requestId>`) saying what changed: the specialist, the time or the services; when the employee changes, the new employee gets the usual new-request push and the previous one's is removed.
- `AppointmentRequest` has `conflicts` (field 16), the scheduled appointments of the same employee that block a pending request's approval, break between appointments included; staff routes fill it (request history, `GET` and `PUT /api/appointments/request/{id}`, booking lookup by reference), and it is always empty on client routes.
- New route `POST /api/appointments/reassign/{businessId}` (body `EmployeeReassignment`, appointments update grant) moves an employee's upcoming appointments and pending requests to another employee; bookings that don't fit stay and are listed with their error code in `ReassignmentResult`, and each moved one sends the same pushes as a single edit.
- Moving bookings to the same employee answers 422 `REASSIGN_SAME_EMPLOYEE` (300041).
- When an employee asks to delete their account, the owner and everyone allowed to update appointments in each business the employee doesn't own get the new shown push `employee.leaving` (key `employee:<employeeId>`, data `businessId`, `employeeId`), with email and Telegram forms, under the business appointments switch; if the employee cancels the deletion they get `employee.staying`.
- `Employee` has `leavesAt` (field 14), the deletion date while the employee's account deletion is scheduled; such an employee is left out of `GET /api/business/{businessId}/employee/bookable`, and a client's booking request for them answers 422 `BUSINESS_EMPLOYEE_LEAVING` (200062).
- Instant booking, `PUT /api/appointments/{id}`, `PUT /api/appointments/request/{id}` and approving a request refuse a slot ending after the employee's `leavesAt` with 422 `EMPLOYEE_LEAVING` (300042); the bulk reassignment keeps such bookings with that code, and `POST /api/appointments/slots` offers no such time.
- The personal data export lists `leavesAt` (field 12) on each employment, and the business data export on each employee.
- `PUT /api/business/{businessId}/employee/{id}/suspension` refuses to suspend an employee who has scheduled appointments or pending requests starting later with 422 `BUSINESS_EMPLOYEE_HAS_UPCOMING_BOOKINGS` (200063); move them with `POST /api/appointments/reassign/{businessId}` first. Reinstating is unchanged.
- `POST /api/business/employee_invitation/redeem` refuses a user whose account deletion is scheduled with 422 `BUSINESS_JOIN_ACCOUNT_DELETION_SCHEDULED` (200064), and the invitation stays usable; the app can tell the user to cancel the deletion first.
- Passkey sign-in and sign-up take `cookieSession` (`VerifySignInRequest` field 4, `VerifyAccountCreationRequest` field 8); when true, the refresh token comes back only as an `HttpOnly; Secure; SameSite=Strict` cookie `__Secure-refresh_token` on `Path=/api/auth/refresh`, and `AuthTokens.refreshToken` is left out of the body.
- `POST /api/auth/refresh` reads that cookie when no `Authorization` header is sent, rotates it, and expires it on 401; the web app must refresh under a cross-tab lock, since two tabs sending the same cookie look like a reused token and sign the device out.
- `DELETE /api/auth/session` now also expires the refresh token cookie; Telegram sign-in, demo routes and the mobile apps are unchanged.
- New route `GET /api/auth/cache_key` returns the caller's device its 256-bit web app cache key (`CacheKey`), created on first request and deleted on that device's sign-out, device deletion and account erasure; a signed-out device answers 404.
- The personal data export says per device whether a cache key exists (`DeviceExport.cacheKeyStored`, field 4), never the key.
- Prod's API is served at `https://app.bookkme.com/api/`, for the web app, the native apps and the website alike; `https://bookkme.app/api/` keeps working, without CORS, only until apps released before this version are no longer supported.
- Prod's passkey relying party is `bookkme.com` (`PasskeyList.rpId`), so passkeys made for `bookkme.app` no longer sign in to prod; a signed-in user adds a new one with `/api/auth/passkey/add` in an app version that uses `bookkme.com`. Dev builds keep `bookkme.app` and call the API at `https://local-app.bookkme.app/api/` over the VPN.
- New routes `POST /api/auth/recovery/start` (body `AccountRecoveryStartRequest`), `/recovery/challenge` (body `EmailConfirmation`) and `/recovery/finish` (body `AccountRecoveryFinishRequest`, with `cookieSession`) let someone whose passkeys are lost add a new one with a code sent to the account's email, while recovery is open for the account.
- `/recovery/start` answers the same for every address, so the app should say that the code comes only if recovery is open, and to contact support otherwise; `/recovery/finish` answers 422 `ACCOUNT_RECOVERY_NOT_OPEN` (31) when recovery expired or was already used.
- A finished recovery keeps the account's other passkeys, also above the limit of 10, and its signed-in devices, and tells the user by email and with the new shown push `account.access_restored` (key `account_recovery`).
- New shown push `account.recovery_opened` (key `account_recovery`, no ids), with email and Telegram forms, tells people to update the app and restore access by a date; on tap, open the app.
- `bookkme.app` now lists the stage apps (`me.bookk.android.stage`, `me.bookk.ios.stage`) for passkeys, and `me.bookk.android.dev` only with the debug certificate; reinstall dev builds signed with the other key.
- The prod Android app is signed with a new production certificate, the only one `bookkme.com` lists and one the server now accepts for passkeys; a prod app signed with the old key can't update in place and must be reinstalled.
- `PUT /api/notifications/{deviceUuid}/token` now gets the account's older devices holding the same token (left over from a reinstall or cleared app data) deleted and signed out, so the phone no longer gets every push twice.
- New routes `PUT /api/business/{id}/logo` (body `BusinessLogoRequest`) and `DELETE /api/business/{id}/logo` set, replace and remove the business's logo, with the business update grant; the server stores a re-encoded copy without the file's metadata.
- The logo must be a square PNG or JPEG of at most 256×256 px and 200 KB, otherwise 422 `BUSINESS_LOGO_FILE_TOO_LARGE` (200065), `BUSINESS_LOGO_FORMAT_UNSUPPORTED` (200066), `BUSINESS_LOGO_NOT_SQUARE` (200067) or `BUSINESS_LOGO_DIMENSIONS_TOO_LARGE` (200068).
- `Business` has `logo` (field 17, `BusinessLogo` with `path` and `version`), null without a logo; `GET` on that path serves the image to anyone without sign-in, cacheable for good while the version matches, and answers 404 `BUSINESS_LOGO_NOT_FOUND` (200069) when there is none.
- The business data export carries the logo, base64 encoded, in `business.logo`.

- `AppointmentSettings` has `onlineBookingPaused` (field 12) and `AppointmentSettingsUpdate` takes it (field 7, null keeps the value), with the appointments update grant; while it is true, `POST /api/appointments/request` and `POST /api/appointments/slots` answer 422 `ONLINE_BOOKING_PAUSED` (300043).
- `BookingInfo` has `onlineBookingPaused` (field 3), so the app can say booking is paused before the client picks services; staff bookings, edits, approvals and pending requests are unaffected.
- `AppointmentSettings` has `maxBookingDaysAhead` (field 13, 730 for every business) and `AppointmentSettingsUpdate` takes it (field 8, null keeps the value); a value outside `1..730` answers 422 `MAX_BOOKING_DAYS_AHEAD_INVALID` (300045).
- `POST /api/appointments/request` starting after today plus that many days in the business time zone answers 422 `BOOKING_TOO_FAR_AHEAD` (300044), and `POST /api/appointments/slots` returns those days empty; staff bookings and requests already sent are unaffected.
- `BookingInfo` has `maxBookingDaysAhead` (field 4), so the calendar can stop at the last bookable date.
- `Employee` has `scheduleFollowing` (field 15: `OWN` 0, `WORKING_WEEK` 1, `FULL` 2) and `EmployeeUpdateModel` takes it (field 15, null keeps the value); every schedule saved with `PUT /api/business/{id}` is copied to followers in the same transaction.
- `WORKING_WEEK` takes the business weekly hours and keeps the employee's own days off and extra working days; `FULL` is an exact copy of the business schedule, days off and extra working days included.
- `PUT /api/business/{businessId}/employee/{id}` that keeps the mode but changes the followed part answers 422 `BUSINESS_EMPLOYEE_SCHEDULE_FOLLOWS_BUSINESS` (200070); a new business's owner gets `FULL`, an employee who joins gets `OWN`.
- `Schedule` has `extraWorkDays` (field 3, `ExtraWorkDay` with `date` 1 and `workingTime` 2), sent and returned on business and employee schedules; an extra working day opens one date with its own hours, even inside a day-off range, and on an open weekday its hours replace that day's.
- Bookings and `POST /api/appointments/slots` accept an extra working day only when the business and the employee both open it; the day summary push uses its hours.
- `PUT /api/business/{id}` answers 422 `BUSINESS_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS` (200071), `BUSINESS_EXTRA_WORK_DAY_IN_PAST` (200072, a date before today in the business time zone that isn't stored yet), `BUSINESS_DUPLICATE_EXTRA_WORK_DAY` (200073) or `BUSINESS_EXTRA_WORK_DAYS_LIMIT_REACHED` (200074, more than 30); an empty range answers `BUSINESS_EMPTY_WORK_HOUR_RANGE` (200042).
- `PUT /api/business/{businessId}/employee/{id}` answers the same cases as `BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS` (200075), `BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_IN_PAST` (200076), `BUSINESS_EMPLOYEE_DUPLICATE_EXTRA_WORK_DAY` (200077) and `BUSINESS_EMPLOYEE_EXTRA_WORK_DAYS_LIMIT_REACHED` (200078); an employee who follows the business hours keeps their own extra working days.
- Past extra working days are deleted daily, and so are employees' past days off, which were kept until now; the app can say past days off are deleted automatically.
- The personal data export lists `extraWorkDays` (field 13) on each employment, and the business data export on the business and each employee.
- Client requests, instant booking, approving a request, `PUT /api/appointments/{id}` and `PUT /api/appointments/request/{id}` answer `EMPLOYEE_BUSY` (300032) with a `BookingServerError` body listing the blocking bookings' times in `conflicts` (field 3) and the break in `breakMinutes` (field 4), and `BUSINESS_TIME_NOT_ALLOWED` (300002) and `EMPLOYEE_TIME_NOT_ALLOWED` (300028) with that date's working hours in `workingHours` (field 5); `errorCode` and `message` keep fields 1 and 2, so apps decoding `SimpleServerError` work unchanged.
- `Appointment.reference` (field 18) and `AppointmentRequest.reference` (field 15) carry a random seven-digit booking reference (1000000 to 9999999), unique within the business; an approved request passes its reference to the appointment, and existing bookings got one with this release.
- New route `GET /api/appointments/reference/{businessId}/{reference}` (appointments view grant) returns `BookingByReference` with the appointment in `appointments` (field 1) and the request in `requests` (field 2), each empty or with one item, both filled when the appointment was approved from that request; 404 when no booking of the business has the reference.
- The history routes `GET /api/appointments/history/{businessId}`, `GET /api/appointments/request/history/{businessId}`, `GET /api/appointments/mine` and `GET /api/appointments/request/mine` take a `reference` filter.
- The personal data export carries `reference` on appointments (field 18) and requests (field 15), the business data export on appointments (field 16) and pending requests (field 10).
- `POST /api/auth/demo` takes the new `businessKind` `EMPTY` (5), which creates the demo business ("My Business" in the device language) with appointments turned on but without services, clients or bookings.
- Development only: the dev setup starts a separate debug service with `POST /api/debug/sign_in` (body `SignInWithoutPasskeyRequest`), which signs in to the account with an email or creates it without a passkey; no published image contains it.
- `Business` has `demoDetails` (field 18, `BusinessDemo` with `startedAt` 1, `expiresAt` 2 and `kind` 3), so the app can show when a demo ends; it is null for a regular business and for demos started before this release, and `demo` (field 15) is unchanged.
- An `Accept-Language` starting with `ru` now counts as Ukrainian instead of English, for the demo's sample business (priced in UAH), notifications and emails; a device already registered switches at its next sign-in.

### Services

- New event `appointment.left_without_employee`, sent by appointments when an account is erased and consumed by notifications.
- New event `appointment.reassigned`, sent by appointments once per person to tell when an appointment gets another employee and consumed by notifications.
- New event `appointment.request_updated`, sent by appointments when staff edit a pending request and consumed by notifications.
- New event `appointment.changed`, sent by appointments when an upcoming appointment gets a new time or other services and consumed by notifications.
- Appointments migration `V17` adds `appointment.employee_removed_at`, `appointment_request.employee_removed_at`, `appointment_request.edited_at`, `appointment_settings.online_booking_paused` and `appointment_settings.max_booking_days_ahead` (730 for existing businesses).
- `appointments-sendReminders` now handles each business's day summaries once a day, in batches of 100 businesses per transaction, so a run no longer rereads every business all evening; an appointment booked for tomorrow after the business's summaries went out no longer sends a late summary.
- Appointments migration `V17` adds `appointment.reference` and `appointment_request.reference` (NOT NULL, unique per business), numbering every existing booking in random order; run `make migration-rehearsal` before deploying, since a duplicate would stop the migration.
- Appointments migration `V17` adds the table `business_day_summary_done` (business ids and dates, deleted a day later by `appointments-deleteSentReminders`), kept off NocoDB like the other reminder claims.
- New events `business.employee_leaving` and `business.employee_staying`, sent by business and consumed by notifications; business now also consumes `auth.account_deletion_scheduled` and `auth.account_deletion_cancelled`.
- Business migration `V25` adds `employee.leaves_at`, `business.logo_version` and the table `business_logo` (each logo up to about 260 KB, deleted with its business), which is not on NocoDB yet.
- `V25` also adds `employee.schedule_following` and gives every owner who is their business's only employee the business schedule: `FULL` when all their days off and extra working days are also the business's, otherwise `WORKING_WEEK` with their own days kept; this can open bookable hours they had closed only in their own schedule.
- `V25` also adds `business.demo_started_at`, `business.demo_expires_at` and `business.demo_kind`, left empty for demos already running, which are gone at most 21 days after the deploy.
- `auth.demo_account_created` carries `startedAt` (field 8); in the microservice stack, deploy business before authorization, or demos started in between have no `demoDetails`.
- Business migration `V25` adds the tables `business_extra_work_day` and `employee_extra_work_day`, and appointments migration `V17` adds `appointment_extra_work_day`; NocoDB reads all three once the database restarts.
- The MariaDB users-init secret is now `monolith-mariadb-users-init-v8`, so the deploy restarts the database once (a few seconds without database).
- `nocodb_writer` may now edit `authorization.authentication.recovery_allowed_until`, and nothing else in that table, so support can open account recovery in NocoDB.
- The daily job `business-deleteDayOffsInThePast` is renamed `business-deletePastScheduleDays`; only its log lines change.
- nginx gets a new `limit_req` zone `business_logo` (60/min per address, burst 100) on `/api/business/{id}/logo`, answering 429 past it.
- Authorization migration `V7` adds the table `device_cache_key`, which stores each key wrapped by the master key and is kept off NocoDB.
- Authorization migration `V7` also adds `authentication.recovery_allowed_until` and opens recovery for 7 days for every existing account that has a passkey and isn't a demo, self-hosted servers included, since the new passkey domain breaks old passkeys; `authentication.recovery_notice` records who still has to be told.
- New event `auth.account_recovery_opened`, sent by the new job `auth-announceAccountRecovery` (every 5 minutes, idle until asked) and consumed by notifications.
- New event `auth.account_recovered`, sent by authorization when a recovery finishes and consumed by notifications.
- The authorization service now needs `APPLICATION_SUBJECT_MASTER_KEY`; the monolith already has it, a standalone authorization service must be given it.
- New event `notifications.device_replaced`, sent by notifications and consumed by authorization, which deletes the device and sends `auth.device_deleted`.
- Notifications migration `V9` adds the table `outbox_event`, kept off NocoDB.
- New internal route `GET /api/internal/bookings/business/{businessId}/employee/{employeeId}` on appointments, called by business before a suspension; it uses the existing `APPLICATION_APPOINTMENTS_SERVICE_HOSTNAME`, so no new setting.
- New internal route `GET /api/internal/account-deletion/{userId}` on auth, called by business when a user joins a business and on each account deletion event; it uses the existing `APPLICATION_AUTH_SERVICE_HOSTNAME`, so no new setting.

### Upgrade

- Release an app version that shows appointments and requests without an employee and opens the new push; older apps show them with an empty employee name.
- Release an app version that opens `appointment.changed` on the appointment; older apps show the push but don't open it.
- Release an app version that shows a leaving employee (`leavesAt`) and opens `employee.leaving` and `employee.staying`; an account deletion asked for before this release is announced with its next reminder, 2 days or 1 day before the deletion.
- Release app versions that upload and show the business logo (bookkme-client#285); older apps ignore `Business.logo`.
- Release app versions that pause and resume online booking and show it to clients (bookkme-client#289); older apps get 422 `ONLINE_BOOKING_PAUSED` with no explanation while a business is paused.
- Release app versions that set the booking limit and stop the client calendar at it (bookkme-client#292); older apps show days past it without slots and get 422 `BOOKING_TOO_FAR_AHEAD` with no explanation; with the default of 730 days only bookings over two years ahead are refused.
- Release app versions that edit extra working days (bookkme-client#288).
- Release app versions that show the booking reference on appointments, requests and their notifications and search by it (bookkme-client#277); older apps ignore it.
- Release app versions that decode `BookingServerError` on client and staff bookings and say which booking or working hours are in the way; older apps keep showing the plain error.
- nginx now caches logos in a 160M tmpfs and its memory limit rises to 448M, so `make infra tags=nginx` restarts nginx instead of reloading it and drops HTTPS for a few seconds; the self-hosting setup gets the same cache.
- The BookkMe privacy policy, DPA and record of processing should say that a deleted employee's upcoming appointments stay with the business for reassignment, and that the businesses an employee works for are told when the employee asks to delete their account; update them with this release.
- Deploy nginx (`make infra tags=nginx`) before the web app uses cookie sessions: `app.` of the website's domain now serves the API routes itself, and the web app must call `/api/` there, never the API domain.
- The privacy policies don't mention the browser's sign-in cookie or the cache key yet; add them before the web app runs outside Telegram.
- Release app versions that call `https://app.bookkme.com/api/` and use `bookkme.com` for passkeys (iOS `webcredentials:bookkme.com`; dev builds `bookkme.app` and `local-app.bookkme.app`), and the website on the same API address; older apps keep reaching the API through `bookkme.app` but can't sign in with a passkey.
- Deploy with `make infra tags=nginx,vpn,monitoring` and then `make deploy v=0.24.0`: nginx moves the API and the `/.well-known/` files, dnsmasq resolves `app.bookkme.app`, and the app takes `bookkme.com` as its domain. Access tokens issued for `bookkme.app` are refused once, and clients refresh.
- Release an app version with the recovery screens (bookkme-client#314) right after this server; once it is in the stores, run `make announce-recovery` in `deployment/ansible`, which tells everyone who hasn't recovered yet by email and push and restarts their 7 days (`make announce-recovery-check` shows how many). Later, support opens recovery person by person, and people whose mailbox is lost still need support.
- While recovery is open, anyone who can read an account's mailbox can recover it without support; if you self-host and kept your domain, close it after the deploy with `UPDATE authorization.authentication SET recovery_allowed_until = NULL;`.
- To open recovery for one account later, run `make account-recovery` in `deployment/ansible`, or the script it calls on a self-hosted server (`docs/email-verification.md`, Account recovery).
- To edit it in NocoDB, restart the database once after the deploy (`docker --context swarm-manager service update --force monolith_database`), since the column doesn't exist when the new grants first run, then add an `authorization` source as `nocodb_writer` (SSL on) if there is none.
- nginx limits the three recovery routes like the other email code routes; the `make infra tags=nginx` run above applies it, and self-hosted servers should copy the new `deployment/selfhost/nginx.conf`.
- If Google Play re-signs the Android app (Play App Signing), add Play's certificate to `android_well_known.json` and `RelyingPartyFactory.kt` before publishing there, or passkeys fail in the Play version.

## 0.23.0

Changes since `monolith/0.22.0`. Lets the staff who provide a service be chosen when the service is created or edited, and sends appointment reminders to clients at the times their business chooses and to employees who turn them on as an evening summary of tomorrow and 15 minutes before each appointment, splits the notification settings into personal and business switches, records when appointments and requests were created, requested and resolved, numbers the fields in the API documentation, and serves per-day analytics totals and client visit history for the business app, reads up to 100 clients by id at once and counts the owner's new clients by source and clients with an account, gives more booking rejections their own error code, records the group name each service was booked under, keeps a client's name, phone and email current on all their appointments and requests, and lets a service group be renamed.

### Clients

- `POST /api/business/{businessId}/service` and `PUT /api/business/{businessId}/service/{id}` take an optional `employees` list (field 9, a message whose field 1 holds the employee ids); the body is otherwise the same `Service`, so older apps keep working.
- On create the listed employees provide the new service; on update the list sets exactly who provides it, an empty list takes it from everyone and no list keeps the current staff.
- Adding or removing anyone but the caller needs the `EMPLOYEES` update permission besides `SERVICES` update, and the caller alone needs `EMPLOYEES` view, else 404; suspended employees can be listed.
- More than 500 ids answers 422 `BUSINESS_SERVICE_EMPLOYEES_TOO_MANY` (200058), an id that is not an employee of the business 422 `BUSINESS_SERVICE_EMPLOYEE_NOT_EXISTS` (200059), and nothing is saved.
- The service response is unchanged; read who provides a service from the employees as before.
- `AppointmentSettings` has `clientReminders` (field 11), a message whose `offsets` (field 1) lists when clients are reminded: `ONE_HOUR` (1), `TWO_HOURS` (2), `ONE_DAY` (3), `TWO_DAYS` (4); every business starts with `ONE_DAY`, and an empty list means no client reminders.
- `PUT /api/appointments/settings/{businessId}` takes `clientReminders` (field 6); leave it out to keep the stored choice, and more than two offsets or a repeated one answers 422 `CLIENT_REMINDERS_INVALID` (300036).
- `NotificationSettings` drops `appointmentEnabled` (field 3) for `personal` (field 5: `appointments` 1, `reminders` 2, both on by default) and `business` (field 6: `appointments` 1 on, `reminders` 2 off, `schedule` 3 off); `PUT /api/notifications/settings` drops field 2 and requires `personal` (field 4) and `business` (field 5), so an older app can no longer save its settings.
- `personal.appointments` covers request approved or declined and cancellations sent to the client, `personal.reminders` the client reminders, `business.appointments` new requests, the request-resolved data push and cancellations for a deleted client, `business.reminders` the 15-minute reminder and `business.schedule` the evening summary; existing users keep their old appointment switch in the first three.
- The evening summary goes one hour after the business closes that day (at most 23:00), or at 19:00 on a day it doesn't work; client and employee reminders and summaries go by push and Telegram, and by email only when neither is turned on and reachable.
- New shown pushes `appointment.reminder` and `appointment.employee_reminder` (key `appointment:<appointmentId>`, data `appointmentId`, `businessId`) and `appointment.employee_day_summary` (key `appointment_day:<businessId>:<date>`, data `businessId`, `date`), listed in `docs/push-notifications.md`; open the appointment or that day's schedule on tap.
- In the personal data export the notifications settings drop `appointmentNotificationsEnabled` (field 1) for `personal` (field 3) and `business` (field 4).
- The business data export lists the client reminder times (`clientReminders`, field 5 of the appointment settings).
- `Appointment` has `createdAt` (field 15), `requestedAt` (16, when the client sent the booking request it came from, empty for staff-entered ones), and `resolvedAt` (17, when it became cancelled, completed, no-show or unresolved, cleared if reopened); all are UTC and set by the server.
- `AppointmentRequest` has `createdAt` (field 12) and `resolvedAt` (13, when it was approved, declined, withdrawn or cancelled as outdated).
- Rows from before this release have their real `createdAt` and `resolvedAt` from their last change, and no `requestedAt`; skip rows with an empty time in analytics.
- The Swagger documentation lists each field's protobuf number and each enum value's number.
- New `GET /api/appointments/analytics/{businessId}/days?from=&to=` returns `AnalyticsDays`: one `AnalyticsDay` per employee per local day with data, amounts as unscaled integers with the business `currency` (field 1, always set) and its `scale` (field 2) given once; the fields are described in Swagger.
- A day's `requests` holds `created` (field 1, requests created that day) and `expired` (field 6, requests cancelled that day because their time passed unanswered), so a day's request figures never change once it is over.
- `from` and `to` are inclusive local dates at most 92 days apart, else 422 `ANALYTICS_RANGE_INVALID` (300037); the owner gets every employee's rows, an employee only their own, anyone else 403 `ANALYTICS_ACCESS_DENIED` (300038), a suspended employee 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034).
- Working minutes are not sent: the app computes them from the schedules it already has.
- New `GET /api/appointments/analytics/{businessId}/visits?since=` returns `AnalyticsVisits`: each client's completed and no-show visits without names (`clients`, field 7), the clients with an upcoming scheduled appointment (`scheduledClientIds`, field 8) and a `syncToken` (field 5) to send as `since` next time; scope, 403 and 404 are as for `/days`.
- The response is the full history with `full` (field 3) set without `since`, with a token older than 7 days or from another business or scope, or after clients were merged; otherwise it holds the visits from `visitsFrom` (field 4, 8 days before the token's date or earlier for a long appointment), which replace the app's copy from that date on.
- A `since` that doesn't decode or is dated in the future answers 422 `ANALYTICS_SYNC_TOKEN_INVALID` (300039); drop the token and download everything again.
- New `POST /api/business/{businessId}/clients/bulk` with `ClientsByIdsRequest.ids` (field 1) returns up to 100 `ClientRemote`s in the order asked, for the names on analytics screens; ids with no client (deleted or erased) are left out, and the response is never kept by the idempotency cache.
- It needs the `CLIENTS` view permission like `GET /clients/{id}` (else 404), and more than 100 ids answers 422 `BUSINESS_BULK_READ_TOO_LARGE` (200054); ask only for the clients the app is about to show.
- New `GET /api/business/{businessId}/analytics/clients?from=&to=` returns `ClientAnalytics`: clients created in the inclusive local-date range with an account (`newOnline`, field 1, taken-over clients included) and without (`newByTeam`, 2), and all current clients with (`withAccount`, 3) and without (`withoutAccount`, 4) an account.
- Only the owner may read it, else 403 `BUSINESS_ANALYTICS_ACCESS_DENIED` (200061); a range that ends before it starts or leaves the years 1970 to 9999 answers 422 `BUSINESS_ANALYTICS_RANGE_INVALID` (200060), and an unknown business 404.
- A price adjustment's `additionalServices`, when not empty, replace the booked services as what was provided instead of being added to them; the analytics per service read them that way.
- `POST /api/appointments/request` and `POST /api/appointments/instant` answer an empty service list, a repeated service or a count below 1 with 422 `SERVICE_SELECTION_INVALID` (300024) instead of `SERVICES_VALIDATION_FAILED`, without spending the offer.
- Both answer an offer older than its 10 minutes with the new 422 `OFFER_EXPIRED` (300040); fetch a new offer and retry, while `SERVICES_VALIDATION_FAILED` (300014) now means only a forged or mismatched offer.
- `POST /api/appointments/request` and `POST /api/appointments/slots` answer a business that doesn't take appointments with 422 `APPOINTMENTS_NOT_ENABLED` (300030) instead of an empty 404.
- Appointments and booking requests, past ones included, now show the client's current name, phone and email after staff edit a client or a user edits their profile, and history search finds the new name; rows booked before 0.23.0 change at the client's next edit.
- `QUOTE_TOKEN_ALREADY_USED` and `SERVICES_VALIDATION_FAILED` have corrected messages; apps should show their own text per error code, not the server message.
- `ServiceSnapshot` (in appointments, requests and price adjustments) has `groupName` (field 6), the service group's name at booking time; show it instead of looking up the current group by `groupId`.
- `ServiceExport` in both data exports has `groupName` (field 4).
- New `PUT /api/business/{businessId}/service_group/{id}` renames a service group: send the `ServiceGroup` with the new `name` and get the stored group back; it needs the `SERVICES` update permission (else 404) and answers 422 `BUSINESS_SERVICE_GROUP_EXISTS` (200010) for a name another group of the business has.
- A renamed group keeps its id and its services, and existing bookings keep the `groupName` they were booked under.
- A service group name longer than 512 characters answers 422 `BUSINESS_SERVICE_GROUP_VALIDATION_ERROR` (200011) on create and rename, instead of a 500 on create.
- The business data export has the three times on appointments (fields 13 to 15) and `createdAt` on pending requests (field 8); the personal data export has them on appointments (fields 15 to 17) and `createdAt`/`resolvedAt` on requests (fields 12 and 13).

### Services

- New events `appointment.reminder`, `appointment.employee_reminder` and `appointment.employee_day_summary`, consumed by notifications.
- The job `business-indexClientContacts` is removed; it indexed clients stored before 0.21.0 for search and has completed in prod.
- A notification for an account deleted before notifications handled it is dropped and logged at info instead of failing into the dead-letter topic and the exhausted-events alert.
- New jobs `appointments-sendReminders` (every minute, successful runs not logged) and `appointments-deleteSentReminders` (daily); a reminder is sent once per appointment, recipient and start time, a reminder whose time passed before the booking is skipped, and a job down for up to 30 minutes catches up.
- Appointments migration `V16` adds `appointment_settings.client_reminders` (default 24 hours), the index `appointment_status_date_start`, the tables `appointment_reminder_sent` and `employee_day_summary_sent`, and the columns `appointment.requested_at`, `appointment.resolved_at` and `appointment_request.resolved_at`, filling both `resolved_at` columns from `updatedAt` on rows that are no longer scheduled or pending.
- `V16` also adds `appointment_request.expired` and sets it on cancelled requests resolved after their slot ended, so older requests withdrawn in the hour before the outdated-requests job ran also count as expired.
- `V16` also adds `appointment.price_currency`, `price_scale`, `base_price_unscaled` and `final_price_unscaled`, fills them from the service and price adjustment rows, makes them NOT NULL, and adds the indexes `appointment_analytics`, `appointment_request_created` and `appointment_request_expired`; run `make migration-rehearsal` to see how long the backfill and index take on prod data and that no row is left without a price, which would stop the migration.
- `V16` also adds `service_group_name` to `appointment_services`, `appointment_request_services` and `appointment_price_adjustment_services`, fills it from a list of prod and dev groups in the script, then makes it NOT NULL; `make migration-rehearsal` fails on it if a service from a group created since that list was taken has been booked.
- The business in `business.updated` and the internal business read carries `currencyCode` (field 8); appointments keeps it as the business currency, and an event without it keeps the stored one.
- `V16` also adds `business_has_appointments.currency`, fills it from each business's booked services and, for the eight prod businesses without appointments, from a list in the script, then makes it NOT NULL; `make migration-rehearsal` fails on it if a business was enabled for appointments since that list was taken.
- `V16` also adds the indexes `appointment_analytics_visits`, `appointment_analytics_employee_visits` and `appointment_business_id_date_end` on `appointment` and the column `business_has_appointments.visits_rewritten_at`; `make migration-rehearsal` shows how long the indexes take on prod data.
- New event `business.client_updated` (`BusinessEvent.ClientUpdated`, sealed under the client's key) carries a client's new name, phone and email with the time they changed, sent by a client edit and by a profile sync; appointments consumes it.
- `business.client_linked` carries the kept client's details (field 7) and is now sealed under the client's key; an event without it links as before.
- The internal booking context carries `clientDetailsUpdatedAt` (field 4), stored with the booking so older details never overwrite newer ones.
- Business migration `V24` adds `client.details_updated_at`, and appointments `V16` also adds `client_details_updated_at` to `appointment` and `appointment_request`; both are nullable, with no backfill.
- A stored idempotent response, and the lock of a request still running, now expire after 5 minutes instead of 10; an app retry later than that runs the write again, and Valkey needs about half the memory for responses.
- Notifications migration `V8` adds the five switch columns to `notification_settings`, copies `appointment_enabled` into the personal appointments, personal reminders and business appointments ones, and gives `appointment_enabled` a default; it is no longer used and will be dropped in the next release.
- nginx answers unknown paths on the API domain with 404 without looking for a file, so scanner requests no longer log `[error] open() … failed` lines; apply with `make infra tags=nginx` (a reload, no restart).
- Alloy's memory limit is 384M instead of 256M, since it held at 80% of the old limit in prod and kept `ContainerHighMemoryUsage` firing; apply with `make infra tags=monitoring` (Alloy restarts on every node and resumes from its saved positions).
- `MariaDBLoginFailed` no longer fires on connections dropped before the login (broken TLS handshakes); a new warning `MariaDBHandshakesAborted` fires on more than 10 of them in 10 minutes; apply with `make infra tags=monitoring`.
- cAdvisor collects only the CPU, memory, network and OOM metrics and the service-name label that the dashboards use, so the database worker's cAdvisor answers within the scrape timeout and `TargetDown` stops firing for it; apply with `make infra tags=monitoring`.

### Upgrade

- Deploy with `make deploy v=0.23.0 stop_first=1`: a 0.22.0 copy left running next to the new one can't create appointments once the price and service group name columns are NOT NULL.
- Release an app version with the new notification settings and the client reminder choice together with this server: older apps fail to save notification settings, and until then every business reminds clients 24 hours ahead and employees can't turn on the evening summary or the 15-minute reminder.
- The BookkMe privacy policy and record of processing should list the reminder records kept for a day; update them with this release.
- If you self-host behind your own reverse proxy, check that it forwards only `/api/auth`, `/api/user`, `/api/business`, `/api/appointments` and `/api/notifications`: `/api/internal`, `/metrics` and Swagger UI need no sign-in, and the dev nginx file the README used to point to forwards all of `/api/`. `deployment/selfhost` is a ready setup that does this.

## 0.22.0

Changes since `monolith/0.21.0`. Gives each employee an optional label for their role in the business, shown in the employee list and to clients picking a specialist, lets the app read one client or one employee by id, lets staff give clients without an account a Telegram username, as their only contact if need be, stores each client's appointment and no-show counts, identifies every push so the app can open what it is about, lets the app remove its push token, turns email notifications on for new email accounts, records whether a business's work hours were saved, reports how many businesses reached each onboarding stage, and lets a person accept the data processing agreement, which creating a business and starting a demo then require.

### Clients

- `Employee` has a new `label` (field 13), the employee's role such as "Senior stylist", returned by every employee response; `BookableEmployee` from `GET /api/business/{businessId}/employee/bookable` has it as field 7.
- `PUT /api/business/{businessId}/employee/{id}` takes `label` (field 13), trimmed, blank stored as none, at most 100 characters, else 422 `BUSINESS_EMPLOYEE_VALIDATION_ERROR` (200021); like every field of that body it is replaced, so send the current label with every update or it is cleared.
- Setting a label needs the same `EMPLOYEES` update permission as the rest of the route, so an employee without it can't change their own.
- The personal data export (`label`, field 11 of each employment) and the business data export include the label.
- New `GET /api/business/{businessId}/clients/{id}` returns one `ClientRemote` to callers who can read clients; a client of another business, a deleted one or a caller without access gets 404 (`BUSINESS_CLIENT_NOT_EXISTS` (200006) when the client is missing), a suspended employee 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034).
- New `GET /api/business/{businessId}/employee/{id}` returns one `Employee`, suspended ones included, to callers who can read employees; an employee of another business, a removed one or a caller without access gets 404 (`BUSINESS_EMPLOYEE_NOT_EXISTS` (200024) when the employee is missing), a suspended caller 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034).
- `POST /api/business/{businessId}/clients`, the client import (`ClientImportEntry.telegramUsername`, field 6) and `PATCH /api/business/{businessId}/clients/{id}` (`ClientUpdateModel.telegramUsername`, field 7) take a Telegram username for clients without an account, stored without a leading `@`; an invalid one answers 422 `BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID` (200056), and in an import rejects only that client.
- A client created or imported with only a Telegram username, no phone or email, is now accepted; 422 `BUSINESS_CLIENT_MISSING_CONTACT_INFO` (200025) now means none of the three was given.
- On update an absent `telegramUsername` keeps the stored one and a blank one removes it; changing it on a client linked to an account answers 422 `BUSINESS_CLIENT_PERSONAL_INFO_NOT_EDITABLE` (200026).
- When such a client books from their own account, their profile's Telegram username replaces the one staff entered, even when the profile has none.
- Creating, updating and importing clients check the body before access, so an invalid body answers 422 even to a caller without access.
- New `GET /api/appointments/client-stats/{businessId}/{clientId}` returns `ClientAppointmentStats`: the client's appointments in any status except cancelled (`appointmentCount`, field 2) and their no-shows (`noShowCount`, field 3), zeros for a client without appointments; callers without appointment view access get 404, a suspended employee 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034).
- Every shown push now has a subject: FCM data `type` plus the ids to open (`appointmentId`, `appointmentRequestId`, `businessId`, `employeeId`), with a matching Android tag and APNs collapse id; the keys and values are listed in `docs/push-notifications.md`, and the app opens the matching screen on tap.
- The new-request push's data also has `type` `appointment.request_created`; its tag and `appointmentRequestId` are unchanged.
- Every appointment and request push also carries the `businessId` it belongs to, so the app opens it in the right business.
- The data-only push that removes a handled request push now has `type` `appointment.request_resolved` instead of `appointment_request_resolved`; match the new value, or the app leaves handled request pushes in the tray.
- New `DELETE /api/notifications/{deviceUuid}/token` removes the caller's push token from that device and answers 204, so it gets no pushes until it sends a token again with `PUT`; a device the caller isn't signed in on gets 404.
- `POST /api/business` answers 422 `BUSINESS_LEGAL_DOCUMENTS_NOT_ACCEPTED` (200057) until the caller has accepted the version in effect of every published document, the data processing agreement included; send them to `POST /api/user/me/legal` and retry.
- `GET /api/user/legal` and `GET /api/user/me/legal` also return `LegalDocument.DATA_PROCESSING_AGREEMENT` (2) once a version is published; show it only to people who run a business, in the privacy section and on the create-business screen.
- `AcceptedLegalDocuments` has `dataProcessingAgreement` (field 3), accepted through `POST /api/user/me/legal` and optional at sign-up and Telegram sign-in.
- `POST /api/auth/demo` must also name the data processing agreement version in effect in `acceptedDocuments`, else 422 `LEGAL_DOCUMENTS_NOT_ACCEPTED` (100004).
- A new account created with an email now starts with the EMAIL notification channel on (before, every channel started off); an account created through Telegram still starts with only TELEGRAM on, and existing accounts keep their settings.
- `Business` has a new `scheduleSet` (field 16), `false` for a new business until a `PUT /api/business/{id}` carries a `schedule`, even one equal to the stored hours; it never goes back to `false`.

### Services

- New internal `GET /api/internal/user/{id}/founder` returns the profile and whether every legal document in effect is accepted; business creation now calls it instead of `GET /api/internal/user/{id}`, and fails while the user service is unreachable as before.
- Internal `CreateUserRequest`/`NewUser` have `startsBusiness` (fields 7/9, default false); deploy user before auth in the microservice stack, or demo starts skip the agreement check.
- Events `appointment.request_approved` (`appointmentId`, field 13), `appointment.request_rejected` (`requestId`, field 14), `appointment.cancelled` (`appointmentId`, field 15), `appointment.cancelled_for_deleted_client` (`appointmentId`, field 9) and `business.employee_invitation_redeemed` (`employeeId`, field 8) carry the id their push points to; events published before the upgrade send their push without a subject.
- Events `appointment.request_created` (field 16), `appointment.request_approved` (field 14), `appointment.request_rejected` (field 15), `appointment.cancelled` (field 16) and `appointment.cancelled_for_deleted_client` (field 10) carry `businessId`; a new-request event published before the upgrade sends its push without it.
- Business migration `V23` adds the nullable `employee.label_encrypted`; the label is encrypted under the employee's key like their name.
- Business migration `V23` also adds `business.schedule_set` and sets it for every business whose stored hours, working days or days off differ from the default Monday to Friday, 9:00 to 17:00.
- Appointments migration `V15` adds `client_appointment_stats` and fills it from the existing appointments of clients that weren't erased; every appointment change keeps it current, a client merge adds the merged clients' counts, and a client erasure or account deletion deletes the row.
- New jobs `business-reportOnboardingStages` and `appointments-reportOnboardingStages` count, every 30 minutes, the non-demo businesses at each setup stage into the gauge `onboarding_businesses{stage}`, shown in the Application dashboard's new Onboarding row; it holds totals only.
- `BusinessDTO` (the internal business read and `business.updated`) has `demo` (field 7), and appointments now consumes `auth.demo_upgraded` to clear it on the upgraded user's businesses.
- Appointments migration `V15` also adds `business_has_appointments.demo`; demo businesses created before this release count as real in the appointments stages until they are erased, at most 21 days after the deploy.

### Upgrade

- Release the app version that matches `appointment.request_resolved` with this one; older apps stop removing handled request pushes.
- The BookkMe DPA and record of processing list what bookable employees show to signed-in users; add the label there before clients show it.
- The BookkMe privacy policy, DPA and record of processing now say businesses may enter a client's Telegram username themselves; publish them with this release.
- Deploy with `make deploy v=0.22.0 stop_first=1`: an old copy still running after `V15` backfills the counts would change appointments without counting them.
- The database restarts once on this deploy (`monolith-mariadb-users-init-v7`) so NocoDB can read every table except sensitive ones: new are `appointments.client_appointment_stats`, `appointments.saved_business`, `authorization.authentication`, `authorization.account_deletion` and each schema's `flyway_schema_history`; sync the NocoDB sources afterwards, and add an `authorization` source as `nocodb_reader` (SSL on).
- Publish the data processing agreement by inserting a `DATA_PROCESSING_AGREEMENT` row into `user.legal_document_version` (`docs/legal-documents.md`) only once the app that knows this document is out: an older app may fail to read `GET /api/user/legal` when it meets the new value, and from that moment nobody can create a business or start a demo without accepting it, and existing owners see it as not accepted in `GET /api/user/me/legal`.
- The BookkMe DPA, privacy policy and record of processing should say that the owner's acceptance of the DPA is recorded with its version, time and user; update them before publishing the DPA version.
- Run `make infra tags=monitoring` for the Onboarding row (`grafana_dashboard_application-v2`).

## 0.21.0

Changes since `monolith/0.20.0`. Takes the user's name as one field at sign-up, adds sign-in from a Telegram Mini App, which creates an account with a placeholder email on first use and keeps the Telegram username on the profile and on the user's business clients, sends notifications to those users through the Telegram bot, gives clients their upcoming bookings across businesses, a list of saved businesses, an employee's free slots and the business's note for clients, stops two bookings from taking the same employee at once, lets owners pick a booking link name for their business, stops push notifications to signed-out devices and identifies the new-request push and tells the employee's devices when the request is handled so the app can remove it, pages and filters the appointment and request histories, gives clients paged histories of their own appointments and requests, pages the client list with server-side client search, erases a deleted account 7 days after the request so the user can cancel, lets Telegram-only accounts confirm their account deletion and data export through the bot, gives clients what they need to remove deleted passkeys from the passkey provider, and adds 14-day demo accounts with a seeded sample business that the user can keep by adding an email and a passkey.

### Clients

- `POST /api/auth/passkey/sign_up/challenge` and `POST /api/auth/sign_up` take the user's full name in one `name` (field 1); `lastName` (field 2) is removed from both and ignored, so send the whole name in `name`.
- The server splits that name at the first space into the first and last name, so a one-word name gives an empty last name and "John D" a one-letter one.
- `PUT /api/business/{businessId}/employee/{id}` now accepts an empty or one-letter `lastName`; `name` still needs at least 2 characters, else 422 `BUSINESS_EMPLOYEE_VALIDATION_ERROR` (200021).
- New `POST /api/auth/telegram/sign_in` takes the Mini App's raw `initData`, a device and, for a new user, `acceptedDocuments`, and returns tokens; send the documents after a 422 `LEGAL_DOCUMENTS_NOT_ACCEPTED` (100004).
- It answers 422 `TELEGRAM_DATA_INVALID` (14) for data not signed by Telegram for this bot, `TELEGRAM_DATA_EXPIRED` (15) once `initData` is over an hour old (reopen the Mini App), and 503 `TELEGRAM_SIGN_IN_UNAVAILABLE` (16) when the server has no bot configured.
- `GET /api/user/me` returns the new `telegramUserId` (field 6), set only for an account created through Telegram sign-in, and the personal data export includes it.
- `GET /api/user/me` also returns the new `telegramUsername` (field 7), taken from the signed `initData` when the account is created and refreshed on every Telegram sign-in; it is empty when the user has no Telegram username, and the personal data export includes it.
- Clients in business responses have a new `telegramUsername` (field 9), set for clients who booked through a Telegram account and kept current when they change it; show it so staff can reach the client on Telegram. Clients that booked before 0.21.0 get it after their next Telegram sign-in.
- An account created this way has the email `<telegram user id>@telegramundeliverable.org`, which is never mailed, so prompt the user to change to a real address; without a passkey they confirm account deletion and data exports through Telegram (below).
- `POST /api/auth/passkey/sign_up/challenge` and `POST /api/auth/email` refuse that domain and its subdomains with the new 422 `EMAIL_DOMAIN_UNSUPPORTED` (17); show it as "use a different email".
- `GET`/`PUT /api/notification/settings` now list the `TELEGRAM` channel, on at first, for accounts created through Telegram; call the Mini App's `requestWriteAccess()` right after sign-in and before turning it back on, since the bot can only write to users who allowed it and a message it can't deliver turns the channel off.
- Telegram is turned off again when the user blocks the bot, and account notifications (dormancy warnings, finished exports) go to Telegram even when it is off while the account has no real email.
- New users' notification settings start with `appointmentEnabled` on; channels still start off (except Telegram for Telegram accounts), so appointment notifications arrive once a channel is on, and existing settings keep their value.
- `PUT /api/notification/settings` now takes only `appointmentEnabled` and each channel's `enabled`, matched by `channel`; ids and `availableToClients` in the request are ignored.
- `POST /api/appointments/{id}/complete` now takes `priceAdjustment.additionalServices` (field 4) as `{serviceId, count}` entries, like the instant appointment request; the old `additionalServiceIds` (field 1) is removed and ignored, so clients must switch.
- Repeated ids, counts below 1 or more than 100 additional services in total answer 422 `SERVICE_SELECTION_INVALID` (300024).
- `PriceAdjustment.additionalServices` in every appointment response is now field 4, a list of `{service, count}` with each service once; the old repeated snapshot list (field 1) is removed.
- New `GET /api/appointments/upcoming` returns the caller's 2 nearest scheduled appointments that haven't ended and 2 nearest pending requests that haven't started, across all businesses, with each appointment's `note` left empty.
- `Appointment` has a new `clientNote` (field 13): the request's note, copied when the request is approved; staff can't edit it, and appointments approved before 0.21.0 have it empty.
- `Appointment` and `AppointmentRequest` in every response have a new `businessName` (fields 14 and 11), the business's current name, so lists across businesses need no separate business lookup.
- New `GET /api/appointments/businesses` lists the caller's saved businesses with `enabled`, `savedAt` and `lastVisitAt` (start of the last completed appointment, absent if none); read names from the business service by id.
- New `POST` and `DELETE /api/appointments/businesses/{businessId}` save and remove a business; saving answers 422 `APPOINTMENTS_NOT_ENABLED` (300030) for a business without appointments and `SAVED_BUSINESSES_LIMIT_REACHED` (300031) past 100 saved businesses.
- `GET /api/appointments/enabled` is removed; use `GET /api/appointments/businesses`.
- The personal data export lists saved businesses and, for the user's own appointments, the client note (`clientNote`); the business export includes each appointment's client note.
- New `PUT /api/business/{id}/link` lets the owner set or change the business's link name (`bookkme.com/{name}`), answering 422 `BUSINESS_LINK_INVALID` (200049), `BUSINESS_LINK_RESERVED` (200050), `BUSINESS_LINK_TAKEN` (200051) or `BUSINESS_LINK_CHANGE_LIMIT_REACHED` (200052, after 3 changes within 90 days, switching back to an earlier name included).
- New `GET /api/business/{id}/link` returns the current link to anyone who can view the business, 404 `BUSINESS_LINK_NOT_FOUND` (200053) when none is set.
- New `GET /api/business/link/{name}` needs no sign-in and returns the business id and current name for a link name, including a name replaced within the last 90 days; open the booking page for that business, and expect 429 past 30 lookups a minute from one address.
- New `POST /api/business/bulk` takes up to 100 business ids (`ids`, field 1) and returns those businesses like `GET /api/business/{id}`, in request order with unknown ids left out; read saved businesses' names with it instead of one call per id, and expect 422 `BUSINESS_BULK_READ_TOO_LARGE` (200054) past 100 ids.
- `GET /api/business/{businessId}/employee` takes an optional `active` query parameter; `active=true` leaves suspended employees out, and without it every employee is returned as before.
- New `GET /api/business/{businessId}/employee/bookable` lets any signed-in user list a business's employees who are not suspended, with only `id`, `businessId`, `name`, `lastName`, `services` and `schedule`; use it to pick the employee for a booking.
- New `POST /api/appointments/slots` takes `businessId`, `employeeId`, `services` (`{serviceId, count}`), `from` and `to` (dates in the business time zone, at most 31 days) and returns each date's free `{start, end}` slots on a 15-minute grid; use it to offer start times before booking.
- It answers 422 `SERVICE_SELECTION_INVALID` (300024) for an empty, repeated or over-100 service selection and the new `SLOT_RANGE_INVALID` (300033) for a range that ends before it starts or spans more than 31 days.
- New `GET /api/appointments/booking-info/{businessId}` lets any signed-in user read the business's `appointmentNote` from its appointment settings, 404 when the business doesn't take appointments; show it on the booking screen.
- Booking an employee who already has a scheduled appointment at that time, including the business's break before and after it, now answers 422 `EMPLOYEE_BUSY` (300032) on `POST /api/appointments/request`, `POST /api/appointments`, `POST /api/appointments/instant` and `PUT /api/appointments/{id}`; pending requests never block, so once one of several requests for the same time is approved, approving another answers `EMPLOYEE_BUSY`.
- These routes no longer answer `APPOINTMENT_EXISTS` (300004) or `REQUEST_EXISTS` (300001): a client's own overlapping bookings are allowed (two services with two employees at once), and staff can book several employees for the same time.
- A passkey challenge is now used once even when two requests send the same `requestId` at the same moment (sign-in, action confirmation, sign-up, adding a passkey); the second answers 422 `CHALLENGE_WINDOW_EXPIRED` (6), so fetch a new challenge.
- A malformed passkey response now answers 422 `VERIFICATION_FAILED` (4) instead of 500, and a sign-in assertion without a user handle answers 422 `PASSKEY_OWNER_NOT_FOUND` (7).
- `POST /api/auth/sign_in` and `POST /api/auth/passkey/confirm_action` answer the new 422 `PASSKEY_UNKNOWN` (26) for a passkey no account has any more, such as one deleted by the user or with its account; call the platform's unknown-credential signal (`PublicKeyCredential.signalUnknownCredential`, Credential Manager `SignalUnknownCredentialRequest`, `ASCredentialUpdater.reportUnknownPublicKeyCredential`) with that credential id so the passkey provider stops offering it.
- Only `PASSKEY_UNKNOWN` means the passkey is gone; `PASSKEY_OWNER_NOT_FOUND` (7) still covers an invalid signature, challenge or origin, so never remove or hide a passkey on it.
- `GET /api/auth/passkey` now returns a `PasskeyList` message instead of a bare list: `rpId` (1), the account's base64url `userHandle` (2) and `passkeys` (3), each with its new base64url `credentialId` (field 6); clients must switch to the new shape.
- After sign-in and after adding or deleting a passkey, pass these to `PublicKeyCredential.signalAllAcceptedCredentials` (Android `SignalAllAcceptedCredentialIdsRequest`, iOS `reportAllAcceptedPublicKeyCredentials`) so passkeys deleted elsewhere disappear from the provider; the route answers 404 once the account is gone.
- `ClientSnapshot`, `RequestClientSnapshot` and `EmployeeSnapshot` in every appointment and request response have a new `erased` (fields 6, 6 and 4): an erased client or employee now comes with `erased` set and an empty `fullName` instead of "Deleted Client" / "Deleted User", so show your own translated text for it.
- An empty `fullName` with `erased` unset means the data is unreadable (a lost key), not deleted.
- Signing out (`DELETE /api/auth/session`) or being signed out by a reused refresh token now removes the device's push token; send it again with `PUT /api/notifications/{deviceUuid}/token` after every sign-in.
- An appointment whose employee deleted their account now keeps that employee's `employee.userId`, an id of no account, instead of the nil UUID; appointments erased earlier keep the nil UUID.
- The new-request notification no longer names the client or the business: it reads "You have a new appointment request on {date}", and its email lists the services and the price.
- The new-request push now has the Android tag and APNs collapse id `appointment_request:<requestId>` and the data key `appointmentRequestId`; match on them to remove the push once the request is handled (`docs/push-notifications.md`).
- Whenever a pending request is approved, declined, withdrawn, cancelled as outdated or deleted with its client, the assigned employee's devices get a data-only push with `type` `appointment_request_resolved` and `appointmentRequestId`; remove the matching request push when it arrives (`docs/push-notifications.md`). It is not sent to an employee who turned off appointment or push notifications.
- Cancellation and decline notifications without a reason now say "no reason given" instead of ending in an empty reason.
- Cancellation and decline emails no longer include the business address, and the decline push title now reads "Request declined".
- When a business removes a client, only the client is notified of the cancelled appointments; the business's employees no longer get a notice for it.
- Cancellation notifications for a client removed by the business or whose employee deleted their account now give that reason in the user's language instead of English.
- In the data exports, `ClientExport` and `EmployeeExport` of the business export have `erased`, and the personal export's appointments have `employeeErased`, with an empty name, instead of the placeholder text.

- `GET /api/business/{businessId}/clients` now returns one page, `ClientPage` (`data` field 1, `nextCursor` field 2), newest client first, instead of the whole list; pass `limit` (1 to 100, default 50) and the previous page's `nextCursor` as `cursor`, and stop when `nextCursor` is absent.
- The same route takes an optional `query` that finds clients whose first or last name starts with every query word (2 letters or more, ignoring case, accents and apostrophes), or by a whole email (ignoring case) or phone (digits only), so the app must search on the server instead of filtering its loaded list.
- A searched page can hold fewer clients than `limit`, even none, and still carry `nextCursor`; keep paging until it is absent.
- Every client response (`ClientRemote` in the client page, create, update, import and the booking context) now carries `createdAt` (field 8); a create request may leave it out, and the server ignores it.
- `GET /api/appointments/request/{businessId}` (the business's pending requests) is removed; new `GET /api/appointments/request/history/{businessId}` returns one page, `AppointmentRequestPage` (`data` field 1, `nextCursor` field 2), of the business's requests in any status, with the same `limit` and `cursor`, to an employee with the appointments view permission.
- It takes the same filters as the appointment history below except `query`; for pending requests pass `status=PENDING`, and for an employee's own pending requests add their `employeeId` and `order=SOONEST_FIRST`.
- `GET /api/appointments/history/{businessId}` takes `limit` and `cursor` instead of `limit` and `offset` and returns `AppointmentPage` (`data` field 1, `nextCursor` field 3); `AppointmentPagination` and its `metadata` (`total`, `page`, `pageSize`) are gone, so keep the same `query` on every page and drop any total count.
- Both histories take optional filters: `clientId`, `employeeId`, one or more `status` (repeat the parameter), and `from` and `to` (inclusive dates in the business time zone, matched against the start), plus `order`, `NEWEST_FIRST` (default) or `SOONEST_FIRST`; send the same filters with every `cursor`.
- `to` before `from` answers 422 `HISTORY_DATE_RANGE_INVALID` (300034), and dates for a business that doesn't take appointments answer 404.
- A `limit` outside 1 to 100 answers 422 `PAGE_LIMIT_INVALID` (900003) and a cursor the server didn't issue answers 422 `PAGE_CURSOR_INVALID` (900004); restart from the first page on the latter, and an empty `cursor` reads the first page.
- New `GET /api/appointments/mine` and `GET /api/appointments/request/mine` page the caller's own appointments (where they are the client) and the requests they sent, across all businesses, as `AppointmentPage` and `AppointmentRequestPage` with the same `limit`, `cursor` and page errors; each appointment's `note` is left empty.
- Both take `period` (`UPCOMING`, soonest first, or `PAST`, newest first; without it everything newest first) and one or more `status`; an appointment counts as upcoming until it ends, a request until it starts.
- These changes are not backwards compatible: release the app update that reads pages together with this version.
- `DELETE /api/auth/account` now schedules the deletion 7 days ahead and answers 200 with `AccountDeletion` (`deletesAt`, field 1) instead of 204; the account keeps working until then, so don't sign the user out, and older apps will wrongly say the account is gone.
- New `GET /api/auth/account/deletion` returns `AccountDeletionStatus` (`deletesAt`, field 1, empty when nothing is pending), and new `DELETE /api/auth/account/deletion` cancels with only an access token (204, also when nothing is pending); show the date and a Cancel button.
- The user gets an account notification when the deletion is requested, 2 days and 1 day before it, and when it is cancelled; signing in does not cancel it.
- An account staff have put on hold answers the deletion request with 422 `ACCOUNT_DELETION_ON_HOLD` (18); tell the user it can't be deleted right now and to contact support.
- New `POST /api/auth/telegram/confirm_action/start` takes `DELETE_ACCOUNT` or `EXPORT_PERSONAL_DATA` with the nil business id and the caller as target and has the bot send the user a button that opens the Mini App with `start_param` `op_<kind>_<challenge>` (`docs/telegram-launch-parameters.md`); it answers 204.
- It answers 422 `ACTION_NOT_CONFIRMABLE_THROUGH_TELEGRAM` (24) for any other action or ids, `TELEGRAM_IDENTITY_MISSING` (19) for an account without Telegram, `TELEGRAM_CHAT_UNREACHABLE` (22) when the bot may not write (call `requestWriteAccess()` and retry), 429 `TELEGRAM_CONFIRMATION_TOO_FREQUENT` (23) within a minute of the last start, and 503 `TELEGRAM_CONFIRMATION_UNAVAILABLE` (25) when the bot isn't set up, failed to send, the notifications service can't be reached, or the account's Telegram chat isn't known yet (retry later).
- New `POST /api/auth/telegram/confirm_action` takes the raw `initData` of the Mini App opened from that button within 5 minutes and returns the same `ActionConfirmationToken` as the passkey route, for the action of the challenge.
- Once confirmed, the bot replaces its message with a note to finish the request in the mini app and removes the button, and a newly sent confirmation deletes the previous unconfirmed one; clients need no change.
- It answers 422 `TELEGRAM_DATA_INVALID` (14), `TELEGRAM_DATA_EXPIRED` (15), `TELEGRAM_CONFIRMATION_EXPIRED` (20) for a used, expired or non-confirmation launch, `TELEGRAM_ACCOUNT_MISMATCH` (21) when opened from another Telegram account (the challenge stays usable by its owner), and 503 `TELEGRAM_CONFIRMATION_UNAVAILABLE` (25) when the server has no bot id.

- New `POST /api/auth/demo` (no sign-in) takes `deviceInfo`, `acceptedDocuments` and the device's IANA `timeZone` and returns tokens of a new 14-day demo account named `Demo` with a never-mailed `@demoundeliverable.org` address; a sample business with services, ten fictional clients and about a week of bookings appears for it shortly after, named and priced in the `Accept-Language` language (English in EUR, Ukrainian in UAH, Polish in PLN; English otherwise).
- The optional `businessKind` (field 4) picks the sample's services: `GENERAL` (0, also when left out), `BEAUTY` (1), `FITNESS` (2), `TUTORING` (3) or `HEALTH` (4); ask the user what they do before starting the demo.
- It answers 429 `DEMO_UNAVAILABLE` (28) while the cap of running demos is reached (1,000 unless an operator changed it), 422 `LEGAL_DOCUMENTS_NOT_ACCEPTED` (100004) or `LEGAL_DOCUMENT_VERSION_UNKNOWN` (100003) for the documents, and 429 without a body past the per-address limit; warn the user that signing out or reinstalling loses the demo.
- A demo account's access tokens carry the `demo` claim and expire no later than the demo; once it ended, `POST /api/auth/refresh` answers 401 `DEMO_EXPIRED` (27), so offer the upgrade instead of signing the user out.
- New `POST /api/auth/demo/upgrade/challenge` (`name`, `email`) mails a code and returns passkey creation options like the sign-up challenge, and `POST /api/auth/demo/upgrade` (the passkey response, `verificationId`, `emailCode`, `name`) keeps the account with that email, name and passkey and returns new tokens without the demo claim; replace both stored tokens.
- Both take the access token while the demo runs, or, for 7 days after it ended, no `Authorization` header and the device's refresh token in `refreshToken`; they answer 401 `INVALID_CREDENTIALS` (8) or `DEMO_EXPIRED` (27), 422 `NOT_A_DEMO_ACCOUNT` (29), `EMAIL_EXIST` (1), `INVALID_EMAIL_FORMAT` (2), `EMAIL_DOMAIN_UNSUPPORTED` (17), and the finish step the passkey and email code errors of sign-up.
- A demo account gets 422 `DEMO_UPGRADE_REQUIRED` (30) from `POST /api/auth/email`, `POST /api/auth/email/confirm`, `GET /api/auth/passkey/add/challenge` and `POST /api/auth/passkey/add/finish`; send it through the demo upgrade instead.
- `POST /api/auth/passkey/sign_up/challenge` and `POST /api/auth/email` also refuse `@demoundeliverable.org` with 422 `EMAIL_DOMAIN_UNSUPPORTED` (17).
- `Business` has a new `demo` (field 15), true for a demo account's business until the account is upgraded; show a Demo badge on its page, since its bookings disappear when the demo is erased.
- A demo account's business gets a link named `demo-` plus 8 random letters and digits; `demo` and every `demo-…` name now answer 422 `BUSINESS_LINK_RESERVED` (200050) for everyone, and `PUT /api/business/{id}/link` answers 422 `BUSINESS_DEMO_RESTRICTED` (200055) to a demo account.
- After the upgrade, the first link name the owner sets replaces the `demo-` name at once, without the 90-day hold and without counting as one of the 3 changes.
- `POST /api/business` lets a demo account own only one business (422 `BUSINESS_OWNED_BUSINESSES_LIMIT_REACHED`, 200045).
- `POST /api/appointments/request` answers 422 `APPOINTMENTS_DEMO_RESTRICTED` (300035) to every demo account, at its own business too; hide booking until the upgrade, while real clients can still book into a demo business.
- The seeded business's two pending requests carry the demo owner's own account as the requesting user.

### Services

- New optional `APPLICATION_TELEGRAM_BOT_ID` (the bot's numeric id) turns Telegram sign-in on; in prod run `make vault-update` (adds an empty `vault_telegram_bot_id`) and set it with `make vault-edit`.
- New optional secret `APPLICATION_TELEGRAM_BOT_TOKEN` (same bot) sends Telegram notifications; in prod set `vault_telegram_bot_token` the same way; `make deploy` refuses to run with the bot id set but no matching token.
- New optional `APPLICATION_TELEGRAM_BOT_USERNAME` builds the Telegram confirmation links, which open the bot's main Mini App (the bot must have BookkMe set as it); in prod run `make vault-update` and set `vault_telegram_bot_username` with `make vault-edit`, since `make deploy` refuses a bot id without a username.
- A standalone `auth` service now needs `APPLICATION_NOTIFICATIONS_SERVICE_HOSTNAME` for notifications' new internal `POST /api/internal/telegram/action_confirmation/{userId}`; when running separate services, update auth and notifications together.
- Push notifications are now sent after the device lookup's transaction instead of inside it, so a retried transaction no longer sends the same push twice.
- A standalone `auth` service now needs `APPLICATION_BLIND_INDEX_KEY`, with the same value as the other services; the monolith already has it.
- Migration authorization `V6` adds the table `telegram_identity`, holding only keyed hashes of the Telegram user id and of the last synced username per account; a Telegram sign-in calls the user service only when the username changed.
- The same authorization `V6` adds the table `account_deletion` (one row per pending deletion, deleted with the account); it cannot fail on existing data.
- New hourly job `auth-handleScheduledDeletions` sends the deletion reminders and erases due accounts, skipping those with `deletion_hold`; new events `auth.account_deletion_scheduled` and `auth.account_deletion_cancelled` go to notifications.
- Migration appointments `V14` adds `appointment_price_adjustment_services.count`, merges rows repeating a service in one adjustment into one row with that count, and adds a unique index on `(price_adjustment_id, service_id)`; data exports still list such a service once per count.
- The same `V14` adds indexes on `appointment(business_id, date_start)`, `(employee_id, date_start)` and `(client_id, date_start)`, the last replacing the index on `client_id` alone, and on `appointment_request(business_id, date_start)` for the paged histories, plus `appointment(client_user_id, date_start)` replacing the index on `client_user_id` alone and `appointment_request(initiator_user_id, date_start)` for the clients' own histories.
- The same `V14` adds `appointment.client_note_encrypted`, the table `saved_business` (erased with the account and with its business) and an index on `appointment(employee_id, date_end)`; existing double bookings of an employee stay and can still be edited as long as their time and employee don't change.
- Migration user `V8` adds `profile.telegram_user_id_encrypted` and `profile.telegram_username_encrypted`; the user service stores the Telegram user id and username encrypted and sends them in `user.updated` (new fields 9 and 10), and notifications saves the id as the user's Telegram target.
- New internal `POST /api/internal/user/{id}/telegram_username`, called by auth on every Telegram sign-in, sends `user.updated` only when the username changed; an invalid username answers 422 `TELEGRAM_USERNAME_INVALID` (100007).
- The same business `V22` adds `client.telegram_username_encrypted`, which business fills for a user's clients from `user.updated`; it cannot fail on existing data.
- New event `auth.device_signed_out` makes notifications clear the device's push token unless it was registered after the sign-out; migration notifications `V7` adds `device.notification_token_updated_at`, empty for existing tokens.
- New event `auth.telegram_action_confirmed` makes notifications edit the bot's confirmation message; notifications keeps the id of each user's last confirmation message in Valkey for 47 hours.
- `appointment.request_created` has a new `serviceNames` (field 14), no longer carries the client name, business name, address and client id (fields 2, 8, 9, 13) and is no longer stored encrypted, `appointment.cancelled` has a new `reasonKind` (field 14), `appointment.cancelled` and `appointment.request_rejected` no longer carry the address (field 8), and `appointment.cancelled_for_deleted_client` loses `cause` (field 8) and is now sent only for a client's account deletion; when running separate services, update appointments and notifications together.
- `appointment.request_created` has a new `requestId` (field 15); events from older instances still read and send their push without the tag.
- New event `appointment.request_resolved` (request id and employee user id), sent by every path that ends a pending request; notifications turns it into the data-only push.
- No email is ever sent to `@telegramundeliverable.org`; these accounts get their notifications, dormancy warnings included, through Telegram.
- The business service's internal `GET /api/internal/client/{userId}/businesses` is removed; when running separate services, update business and appointments together.
- Migration business `V22` adds the tables `business_link` and `business_link_change`, deleted with their business; the daily job `business-deleteReleasedBusinessLinks` frees replaced names after 90 days, and deleting a business frees its names at once.
- The same business `V22` adds `client.created_at` (filled from `last_activity_at`, at most the migration time), `client.phone_index` and the table `client_name_token` (keyed hashes of 2 to 4 letter name prefixes, about 6 rows per client) for client search.
- New job `business-indexClientContacts` (every 10 minutes, one pass per start) fills the name tokens and phone hash of clients stored before this version; a client whose key is lost stays unfound by name and phone.
- The website's domain (`SITE_DOMAIN_NAME` and its `www.`) can now create and use passkeys for the API domain: nginx serves `/.well-known/webauthn` listing those origins, and the server accepts them from the new optional `APPLICATION_SITE_DOMAIN_NAME` (prod sets it from the vault's `EMAIL_DOMAIN_NAME`). The API's own origin now comes from `APPLICATION_DOMAIN_NAME` instead of a fixed `https://bookkme.app`, so a self-hosted server accepts passkeys on its own domain.
- nginx gets a new `limit_req` zone `business_link_resolve` (30/min per address, burst 30) on `/api/business/link/`.
- Migration authorization `V6` also adds `authentication.demo_expires_at` with an index, and business `V22` adds `business.demo` (default false); neither can fail on existing data.
- The same authorization `V6` adds the one-row table `demo_settings`; set `max_active_accounts` to change the cap of running demos at once (`NULL` means 1,000, `0` turns demos off).
- New daily job `auth-deleteExpiredDemoAccounts` erases demo accounts 7 days after their demo ended, like an account deletion (`erased_account` record, `auth.user_deleted`), skipping those with `deletion_hold`.
- New events `auth.demo_account_created` (business seeds the sample business) and `business.demo_business_seeded` (appointments turns appointments on for it and books about a week of samples), and `auth.demo_upgraded` (business clears the demo flag); in the monolith they stay in-process.
- New internal `POST /api/internal/user/{id}/demo_upgrade` replaces a demo profile's placeholder email and name in one write; when running separate services, update user before auth.
- New metrics `auth_demo_started_total`, `auth_demo_upgraded_total` and `auth_demo_erased_total` show demo conversion.
- A demo device's refresh token is kept until 7 days after its demo ends, and `auth-deleteInactiveDevices` leaves demo accounts' devices alone; the demo erasure removes them.
- nginx now allows browser calls to every `/api/` route from the website's domain (`SITE_DOMAIN_NAME` and its `www.`) through CORS, answering preflight requests itself and accepting the request headers the client apps send (`User-Agent`, `X-Debug`, `X-App-Version`, `X-Platform`, `Idempotency-Key`); other origins get no CORS headers.
- The client web app gets its own `webapp` stack (`bookkme-webapp` image, deployed with `make deploy-webapp v=<version>`), served by nginx on `app.` of the website's domain (`app.bookkme.com`), which may call the API through CORS and use passkeys like the website.
- The website's certificate now covers `*.` of its domain instead of only `www.` (acme-sh config `acme-certificates-v2`, which reissues it once).
- nginx sends `Cross-Origin-Opener-Policy: same-origin` and `Cross-Origin-Embedder-Policy: require-corp` for the web app (`app.` and the VPN-only `local-app.`), replacing any value the web app sets; apply with `make infra tags=nginx`.
- New alert `WebAppDown` fires when no web app container has run for 5 minutes.
- A scheduled job's successful run is now one DEBUG line, `Scheduled job '<name>' completed in <duration>`, instead of two; the every-minute `auth-reapplyErasures` and `business-reapplyErasures` log only failures.
- The HTTP client used for push notifications (`org.apache.hc`) now logs only warnings, even with `APPLICATION_LOG_LEVEL=debug`, so its debug logs no longer contain the Firebase access token, device push ids or notification text.

### Upgrade

- The VPN-only `local.` host now sends `/api/` to port 80 of the VPN client's own machine and everything else to its port 8080; run `make infra tags=nginx` (nginx reloads without a restart).
- The new VPN-only `local-app.` host does the same for a web app running on the VPN client's port 8081, in the same `make infra tags=nginx` run; the VPN's DNS resolves it after `make infra tags=vpn` (config `dns-config-v9`, a short DNS restart for VPN clients).
- New optional `APPLICATION_PASSKEY_EXTRA_ORIGINS` lists more origins that may use passkeys; the dev environment sets `https://local-app.bookkme.app`, and prod leaves it unset.
- nginx gets a new `limit_req` zone `auth_demo` (1/min per address, burst 3) on `POST /api/auth/demo`, and puts `demo/upgrade/challenge` under `email_code_send` and `demo/upgrade` under `email_code_redeem`; applied by the `make infra tags=nginx` run below.
- Before deploying, check prod for links that are now reserved (`SELECT name FROM business.business_link WHERE name = 'demo' OR name LIKE 'demo-%'`); they keep working for their business, generated demo names skip them, and only their owner can't set them again once replaced.
- The BookkMe privacy policy and the self-hosting template need the demo accounts: no email until kept, data erased 7 days after the 14-day demo ends unless upgraded.
- Run `make infra tags=nginx` for the new rate limits, CORS and `/.well-known/webauthn` (nginx reloads without a restart), in the same deploy as this version, so the website's passkey origins are accepted by both.
- For the web app, add a proxied (orange-cloud) Cloudflare `A` record for `app.bookkme.com` pointing at the manager, run `make infra tags=nginx,monitoring`, then `make deploy-webapp v=<version> first=1` once `bookkme-webapp:<version>` is published; the registry token needs read access to that package.
- The BookkMe privacy policy, DPA Annex 1 and record of processing now describe booking link names and their 90-day hold; publish them with the next BookkMe document version.
- The BookkMe privacy policy, DPA and record of processing, and the self-hosting privacy template, now say that clients are also found by keyed hashes of the first letters of their names; publish them with the same document version.
- The next release removes `business-indexClientContacts`; deploy it only after this version has finished a pass in prod, when `SELECT COUNT(*) FROM business.client c WHERE NOT EXISTS (SELECT 1 FROM business.client_name_token t WHERE t.client_id = c.id)` counts only clients whose key was lost.
- The BookkMe privacy policy, terms, DPA and record of processing, and the self-hosting templates, now describe Telegram sign-in and notifications, confirming account deletion and data exports through the Telegram bot in the Mini App, the 7-day account deletion wait and the employee details, days off included, that any signed-in user sees; publish them only once the Telegram confirmation is live, with the same document version, and set the privacy policy's URL on the Telegram bot in BotFather.
- The renamed secret `monolith-mariadb-users-init-v6` lets NocoDB read `authorization.demo_settings` and `business.user_limits` and edit only their `max_active_accounts` and `max_businesses`. It restarts the database once on deploy, before the app creates `business_link`, `business_link_change` and `demo_settings`; after the deploy, run `docker --context swarm-manager service update --force monolith_database` once (a few seconds without database) so NocoDB can use them.

## 0.20.0

Changes since `monolith/0.19.0`. Sends email through the Hostinger Mail API instead of Postmark, deletes sent copies after 5 years, checks bookings against the employee's schedule and accepts bookings across midnight, lets one person own several businesses, limits how much a business or person can create, removes the one-time client-name indexing job that 0.19.0 ran, and adds a Grafana dashboard for the website and alerts for certificate renewal.

### Clients

- Code emails, account notices and their push notifications now call the service BookkMe instead of Bookk, in every language.
- Data exports now download as `bookkme-personal-data.json` and `bookkme-business-data.json` (`Content-Disposition` of `GET /api/user/export/download` and `GET /api/business/{businessId}/export/download`).
- `EMAIL_UNDELIVERABLE` (910005) now comes only for an address the mail API refuses outright; a bounce after sending is no longer reported, so the code is simply never received.
- Booking a request (`POST /api/appointments/request`), approving it (`POST /api/appointments`), booking instantly (`POST /api/appointments/instant`) and moving an appointment (`PUT /api/appointments/{id}`) now also reject a slot outside the employee's own working days, hours or days off with the new `EMPLOYEE_DATE_NOT_ALLOWED` (300027) or `EMPLOYEE_TIME_NOT_ALLOWED` (300028); show only slots inside both schedules.
- `DATE_NOT_ALLOWED` (300003) and `TIME_NOT_ALLOWED` (300002) are renamed `BUSINESS_DATE_NOT_ALLOWED` and `BUSINESS_TIME_NOT_ALLOWED` with the same values and now mean only the business schedule; the business schedule is checked first.
- A working range whose end is before its start (20:00 to 00:00, 22:00 to 02:00) now runs past midnight, and ranges that meet at midnight join, so a booking that starts one day and ends the next is accepted.
- Saving a business (`PUT /api/business/{id}`) or an employee answers 422 `BUSINESS_EMPTY_WORK_HOUR_RANGE` (200042) or `BUSINESS_EMPLOYEE_EMPTY_WORK_HOUR_RANGE` (200043) for a working range that starts and ends at the same time; such a range already stored covers no time.
- Approving a request can now answer 422 `BUSINESS_EMPLOYEE_SUSPENDED` (200033) or 404 `BUSINESS_EMPLOYEE_NOT_EXISTS` (200024) when its employee was suspended or removed.
- New employees, the owner of a new business included, start with the business's working days and hours; saving the business schedule later doesn't change any employee, so an employee left without working days can't be booked.
- Moving an appointment while keeping its employee still works when that employee is suspended (their schedule applies) or removed (only the business schedule applies).
- Creating an employee invitation (`POST /api/business/{businessId}/employee_invitation`), joining a business (`POST /api/business/employee_invitation/redeem`) or reinstating a suspended employee (`PUT /api/business/{businessId}/employee/{id}/suspension`) answers 422 `BUSINESS_EMPLOYEES_LIMIT_REACHED` (200044) once the business has 100 active employees; suspended ones don't count.
- A user can now own several businesses: `POST /api/business` no longer answers `BUSINESS_ALREADY_EXIST` (200001), which is removed, and answers 422 `BUSINESS_OWNED_BUSINESSES_LIMIT_REACHED` (200045) once the user owns 20; joining a business as an employee has no such limit.
- The personal data export lists every business the user owns in `businesses.ownedBusinesses` instead of one `businesses.ownedBusiness`.
- Creating a client (`POST /api/business/{businessId}/clients`) answers 422 `BUSINESS_CLIENTS_LIMIT_REACHED` (200046) at 20,000 clients, and an import (`POST /api/business/{businessId}/clients/import`) creates clients up to the limit and rejects the rest with that code; clients booking through the app are never refused.
- Creating a service answers 422 `BUSINESS_SERVICES_LIMIT_REACHED` (200047) at 300 services, and a service group `BUSINESS_SERVICE_GROUPS_LIMIT_REACHED` (200048) at 50 groups.
- Booking a request (`POST /api/appointments/request`) answers 422 `PENDING_REQUESTS_LIMIT_REACHED` (300029) while the user already has 10 requests waiting at that business; `GET /api/appointments/settings/{businessId}` returns the limit as `maxPendingRequestsPerClient`.
- New `POST /api/appointments/request/{id}/withdraw` lets the person who made a pending request take it back (204); someone else's or an unknown request answers 404, an answered one 422 `REQUEST_ALREADY_APPROVED` or `REQUEST_ALREADY_DECLINED`.
- Asking for a passkey challenge (`GET /api/auth/passkey/add/challenge`) or adding a passkey (`POST /api/auth/passkey/add/finish`) answers 422 `PASSKEYS_LIMIT_REACHED` (13) once the account has 10 passkeys; `add/finish` answers 204, not 201 as documented before, and 404 when the signed-in account no longer exists.

### Services

- Emails (codes and notifications) go out through the Hostinger Mail API from one mailbox's own address; Postmark and its settings are removed.
- `APPLICATION_POSTMARK_SERVER_TOKEN` and `APPLICATION_EMAIL_FROM` are replaced by `APPLICATION_HOSTINGER_MAIL_TOKEN` (`development_token` still logs instead of sending), `APPLICATION_HOSTINGER_MAILBOX_ID` and `APPLICATION_EMAIL_SENDER_NAME`; auth and a standalone notifications service fail to start emailing without them.
- New job `auth-deleteExpiredSentEmails` deletes, once a week, the copies Hostinger keeps in the sending mailbox's Sent folder once they are 5 years old.
- The job `appointments-indexClientNames` is removed; appointments stored before 0.19.0 that it hasn't indexed are found by service name only.
- Migrations business `V21` and appointments `V13` add empty limit columns (`business.max_employees`, `max_clients`, `max_services`, `max_service_groups`, `appointment_settings.max_pending_requests_per_client`) and the table `business.user_limits` (`max_businesses`, the businesses one person may own), and replace the unique index on `business.user_id` with a plain one; set one to raise or lower that limit for a single business or person, see Creation limits in `README.md`.
- Business migration `V20` gives every employee with no working days the working days and hours of a business that has any; such employees were bookable at any business hour until now.

### Monitoring

- New Grafana dashboard **Website**: traffic, status, response time and bandwidth from nginx, top pages, referrers, countries and 404s from its logs, and the site container's memory and CPU.
- nginx logs website requests as `site_access` JSON lines without the user agent or query string; the API domain's logging is unchanged.
- New alerts `SiteDown` (no site container for 5 minutes) and `SiteErrors` (more than 10% 5xx in 10 minutes) in `prometheus/site_alerts.yml`; Prometheus scrapes Alloy as job `alloy`.
- New Loki alerts on acme-sh's log: `CertificateRenewalFailed` (a nightly renewal or its copy into nginx failed), `SiteCertificateMissing` (the website serves the self-signed placeholder) and `CertificateRenewalNotRunning` (no nightly check in 26 hours).

### Upgrade

- Deploy only after 0.19.0 has run in prod and its indexing pass finished: `SELECT COUNT(*) FROM appointments.appointment WHERE client_name_encrypted IS NOT NULL AND client_name_index IS NULL` should leave only appointments whose client key was lost.
- Prod: run `make vault-update` (drops `vault_postmark_server_token`), then set `vault_hostinger_mail_token` and `vault_hostinger_mailbox_id` with `make vault-edit`; the deploy refuses either one unset. Add the sending mailbox domain's Hostinger SPF and DKIM records in Cloudflare first.
- Keep nothing you want to keep in the sending mailbox's Sent folder: the app deletes everything there older than 5 years.
- Prod: run `make infra tags=nginx,monitoring` for the website dashboard (`prometheus_cfg-v3`, `prometheus_site_alerts_cfg-v1`, `alloy_cfg-v3`, `grafana_dashboard_website-v1`, `loki_certificate_rules_cfg-v1`); nginx reloads without a restart.

## 0.19.0

Changes since `monolith/0.18.0`. Finishes the 0.18.0 encryption rollout (plaintext personal data dropped, owners required, whole-name appointment search, safe reads and writes of data whose key was lost) and adds security alerts for breach detection.

### Clients

- `GET /api/appointments/history/{businessId}?query=` now matches the client's whole name (ignoring case and surrounding spaces) instead of any part of it; part of a service name still matches.
- `POST /api/auth/refresh` with a refresh token that was already exchanged now really signs its device out (the sign-out used to be rolled back); the app must sign in again on that device.
- Appointment, client and employee lists no longer fail with 500 when one row's encryption key was lost in a restore and created again later; that row's unreadable fields read as empty.
- Editing a profile, client, employee, appointment or request whose key was lost now keeps the fields the edit doesn't change instead of storing them as empty, and the re-entered fields read back.

### Services

- `BusinessDTO.ownerUserId` (6) is now required; a `BusinessEvent.Updated` or `getBusinessById` answer without it fails to decode.
- The jobs `appointments-fillBusinessOwners`, `user-encryptPlaintextProfiles`, `notifications-encryptPlaintextTargets`, `business-encryptPlaintextContacts` and `appointments-encryptPlaintextSnapshots` are removed; a standalone notifications service no longer runs a scheduler.
- New job `appointments-indexClientNames` gives appointments stored before 0.19.0 their searchable client-name index in one pass after each start of the service (retried every 10 minutes until a pass finishes); until then, those appointments are found by service name only.
- The user service's handling of `AuthEvent.UserDeleted` now fails (and the event is parked like any other failure) when Valkey can't drop the cached profile, instead of leaving it cached; a profile is cached only when all its fields are readable.
- A write under a person's key and that person's erasure now wait for each other, so an erasure running at the same time can't leave notification settings or targets behind.

### Monitoring

- `personal_data_key_missing_total{source}` (alert `PersonalDataKeyMissing`) now also counts data its key can't open, such as a field sealed under a key that was lost and created again, and stored events that fail authentication, which the outbox relay used to drop as unreadable.
- New metrics: `auth_refresh_token_reused_total`, `email_code_send_limited_total`, `email_code_rejected_total{reason}` and `http_server_response_size_bytes{method,route}` (responses sent before routing, such as idempotent replays, under `route="unrouted"`).
- New security alerts in `prometheus/security_alerts.yml` and `loki/security_rules.yml` (Loki's ruler now sends to Alertmanager); thresholds under Monitoring, Security alerts, in `deployment/ansible/README.md`.
- nginx logs logins and refused logins on the VPN-only admin hosts as `admin_auth` JSON lines; the public host's logging is unchanged.
- Alloy reads `ssh.service` from each node's journal and sends an email for every SSH and admin panel login, Ansible runs included.
- NocoDB no longer sends error reports and hides its welcome questions, tours, support chat and product feed; it is pinned to `manager-1` (label `admin=true`), where its setup volume lives.

### Upgrade

- Upgrade from 0.18.0 only, never straight from 0.17.0, and only after its encryption jobs finished.
- User `V7`, notifications `V6`, business `V19` and appointments `V12` drop the plaintext personal-data columns and make the encrypted name and email columns NOT NULL. Before deploying, check that no profile, client, employee, notification target, appointment or request still has a plaintext column set or its encrypted name or email NULL; `V12` would drop such values silently.
- Appointments `V12` adds `appointment.client_name_index` with an index on (`business_id`, `client_name_index`).
- Appointments `V12` makes `business_has_appointments.owner_user_id` NOT NULL and fails on a `NULL` there; before deploying, `SELECT COUNT(*) FROM appointments.business_has_appointments WHERE owner_user_id IS NULL` must return 0.
- Before deploying, `SELECT COUNT(*) FROM appointments.exhausted_event WHERE original_topic = 'business.updated'` must return 0 for rows parked before the 0.18.0 deploy; replay or delete them first, since 0.19.0 can't decode them.
- Run `make infra tags=hosts` (keeps every node's journal on disk, which Alloy mounts) before `make infra tags=nginx,monitoring`; a node without `/var/log/journal` can't start Alloy.
- Run `make infra tags=swarm,admin` (the `admin=true` label first, then NocoDB); without the label NocoDB can't be scheduled.
- Turn on Cloudflare's DDoS and WAF notifications and Postmark's account security notifications (list under Monitoring, Security alerts).

## 0.18.0

Changes since `monolith/0.17.0`. Sign-up verifies the email with a code before the account exists, the email changes only through a code sent to the new address, business clients are matched to accounts by that verified email only, and notifications can now go out by email, and the in-app contact form is gone in favour of support email; older apps can no longer sign up.

### Clients

- `POST /api/auth/passkey/sign_up/challenge` now emails a 6-digit code (10 minutes) in the `Accept-Language` language and returns `SignUpChallengeResponse` with `emailVerification` (6); it can answer 422 `EMAIL_UNDELIVERABLE` (910005) and 429 `EMAIL_CODE_RESEND_TOO_SOON` (910004). Call it again to resend.
- `POST /api/auth/sign_up` requires `verificationId` (6) and `emailCode` (7), else 400, and answers a bad code with 422 `EMAIL_CODE_INVALID` (910001), `EMAIL_CODE_EXPIRED` (910002) or `EMAIL_CODE_ATTEMPTS_EXCEEDED` (910003). The account takes the address the code was sent to; `userInfo.email` is ignored.
- The sign-up passkey challenge now lives 10 minutes, as long as the code.
- New `POST /api/auth/email` (`EmailChangeRequest`) emails a code to a new address, and `POST /api/auth/email/confirm` (`EmailConfirmation`) stores it; errors as above, plus `EMAIL_EXIST` (1) and `INVALID_EMAIL_FORMAT` (2).
- `PATCH /api/user/me` no longer changes the email: a different one returns 422 `EMAIL_CHANGE_REQUIRES_VERIFICATION` (100006). Send the stored email back or leave it null.
- Several clients of a business may now share a phone: creating, updating and importing clients return `BUSINESS_CLIENT_EXISTS` (200004) only for a taken email.
- A user's first booking takes over only the business's client holding their email, never one holding just their phone (that one stays and the user gets a new client), and a profile change merges clients by email only.
- `GET`/`PUT /api/notification/settings` now include the `EMAIL` channel (off by default); turning it on emails every notification the user gets, in the language of the device they signed in to last.
- Account notices (dormancy warnings, data export ready) are always emailed to the account's address, even with the email channel off.
- `POST /api/user/contactus` is removed (404); link users to the support email instead. The data export no longer has `contactMessages`.
- `POST /api/appointments/enabled/{businessId}` answers 404 when the business's owner has deleted their account.
- An appointment's client who deleted their account now shows as "Deleted Client" (was "Deleted User"), like a client the business deleted.
- A business data export is discarded (status `NONE`, a new one can start at once) when the business loses a client or employee to a deletion, retention or account deletion; personal and business exports ready before the upgrade are deleted too.
- Prod nginx limits each IP to 6 code sends at once, then one per 30 s (`sign_up/challenge` and `POST /api/auth/email` together), to 11 code checks, then one per 6 s (`sign_up` and `email/confirm`), and to 21 `GET /api/auth/passkey/sign_in/challenge`, then one per 6 s; beyond that it answers 429 with an HTML body, so treat any 429 as "try again later".

### Services

- Every email now goes to Postmark with open and link tracking off (`TrackOpens=false`, `TrackLinks=None`), whatever the Postmark server or stream settings say.
- New internal route `POST /api/internal/user/{id}/email`, the only writer of a user's email after sign-up. The unused `UserClient.deleteUser` is gone.
- `BusinessEvent.ClientLinked` from a booking now always has empty `mergedClientIds`; only a profile email change still merges.
- `BusinessDTO` (in `BusinessEvent.Updated` and `getBusinessById`) has a new `ownerUserId` (6); appointments now drops the businesses of a deleted account on `AuthEvent.UserDeleted` itself, and `BusinessEvent.Deleted` still covers businesses whose owner it hasn't filled in yet.
- `POST /api/internal/user` now publishes `UserEvent.Updated` for the new user, so notifications learns the sign-up email.
- New `deletion_hold` flag on `authorization.authentication` and `business.client`, set by staff in the database: `auth-handleDormantAccounts` neither warns nor deletes a held account, and `business-deleteInactiveClients` skips a held client.
- `AppointmentEvent.RequestApproved`, `RequestRejected` and `Cancelled` no longer carry `clientName` (2) and `employeeName` (4); `RequestCreated` drops `employeeName` (4) and gains `clientId` (13); `clientUserId` (1) of `RequestCreated`, `RequestApproved` and `RequestRejected` is never null.
- `AppointmentRequest.client.userId` (5) is always set to the client's own account.
- `UserEvent.Updated`, `AppointmentEvent.RequestCreated` and `BusinessEvent.EmployeeInvitationRedeemed` are now stored encrypted under their person's key in `outbox_event` and `exhausted_event`; an event whose person was erased before delivery or replay is dropped.
- Every erasure (account deletion, client deletion and retention, client merges, a dropped business) now also shreds the erased people's keys in each service, so their encrypted events and exports can no longer be read.
- User profiles (name, last name, email, phone) are now stored encrypted under the user's key; email and phone uniqueness ignores case and surrounding spaces.
- Notification email and Telegram targets are now stored encrypted under the user's key; a target whose key is missing counts as no target, so that user gets no email until their next profile update.
- Business clients (name, last name, phone, email, notes) are now stored encrypted under each client's key and employees under their user's key; a client's email stays unique within the business ignoring case and surrounding spaces.
- Appointment and request client details and notes are now stored encrypted under the client's key and employee names under the employee's; searching appointments by client name now matches the query literally (no `%`/`_` wildcards).
- A `UserEvent.Updated` delivered after the account's deletion no longer re-creates the deleted user's notification settings.
- New counter `personal_data_key_missing_total{source}` counts data left unreadable because a person's key is missing (a key lost in a restore, never an erasure), by event topic or table; it should stay at zero. A profile whose key is missing reads with empty fields until the user re-enters them.

### Upgrade

- Legal drafts in `docs/legal/` now include Polish, configurable operator/jurisdiction details, provider transfer terms, Postmark's 45-day message retention and business-lifetime appointment history; complete the linked reviews and publish new BookkMe privacy-policy and terms versions before using the revised texts.
- Notifications migration `V5` offers the email channel on existing settings rows; it cannot fail on existing data.
- User migration `V6` drops `contact_form` and every stored contact message; save any you still need before deploying.
- Business migration `V18` drops the client phone indexes `client_business_id_phone_unique` and `client_phone` and adds `client.deletion_hold`; authorization migration `V5` adds `authentication.deletion_hold`. Neither can fail on existing data.
- User `V6`, business `V18`, notifications `V5` and new appointments `V11` create the empty key schemas `user_short_retention`, `business_short_retention`, `notifications_short_retention` and `appointments_short_retention` (a `subject_key` table each), which the app's database user needs `ALL PRIVILEGES` on, or the first of them fails with `Access denied … to database '<schema>_short_retention'` and leaves a failed Flyway row to delete.
- User `V6` makes the plaintext `profile` columns nullable and adds encrypted and blind-index ones; the new `user-encryptPlaintextProfiles` job (every 10 minutes) then encrypts every existing profile. Before deploying, `SELECT LOWER(TRIM(email)) e FROM user.profile GROUP BY e HAVING COUNT(*) > 1` (and the same for `phone`) must return nothing, or the job fails on that batch.
- Notifications `V5` makes `notification_email_targets.email` and `notification_telegram_targets.telegram_tag` nullable and adds encrypted columns; the new `notifications-encryptPlaintextTargets` job (every 10 minutes) then encrypts the existing targets. Nothing to do.
- Business `V18` makes the plaintext `client` and `employee` name columns nullable and adds encrypted columns and `client.email_index`; the new `business-encryptPlaintextContacts` job (every 10 minutes) then encrypts every existing client and employee. Before deploying, `SELECT business_id, LOWER(TRIM(email)) e FROM business.client WHERE email IS NOT NULL GROUP BY business_id, e HAVING COUNT(*) > 1` must return nothing, or the job fails on that batch.
- Appointments `V11` makes the plaintext name and note columns of `appointment` and `appointment_request` nullable and adds encrypted ones; the new `appointments-encryptPlaintextSnapshots` job (every 10 minutes) then encrypts every existing appointment and request. Nothing to do.
- User `V6` and business `V18` add `data_export.key_id` and delete every export document built before 0.18.0; affected users and owners just start a new export.
- Appointments `V11` adds `business_has_appointments.owner_user_id` (nullable); the new `appointments-fillBusinessOwners` job (hourly, first run at start) fills it from business and drops businesses that no longer exist or whose owner is deleted. Nothing to do; 0.19.0 makes it NOT NULL.
- User `V6`, business `V18`, appointments `V11` and notifications `V5` add `shredded_subject`, a binlogged list of shredded key ids that a restore uses to destroy those keys again; it cannot fail on existing data.
- Every service's migration adds `personal_data_encrypted` to `outbox_event` and `exhausted_event` (notifications: `exhausted_event` only); it cannot fail on existing data.
- Appointments `V11` makes `appointment_request.client_user_id` NOT NULL and fails on a `NULL` there; before deploying, `SELECT COUNT(*) FROM appointments.appointment_request WHERE client_user_id IS NULL` must return 0 (`V10` filled every row).
- Prod: deploy 0.18.0 with `make deploy v=0.18.0 stop_first=1`, which stops the 0.17.0 app before starting the new one, so no 0.17.0 copy relays or consumes events with encrypted fields; expect a short outage while it starts.
- Set `APPLICATION_POSTMARK_SERVER_TOKEN`, `APPLICATION_EMAIL_FROM` and `APPLICATION_EMAIL_CODE_SECRET` (at least 32 bytes) for auth (the monolith in prod), or every sign-up and email change fails with 500. A standalone notifications service now needs the first two as well, or its event handling fails to start.
- User, business, appointments and notifications (the monolith in prod) now need `APPLICATION_SUBJECT_MASTER_KEY` (base64 of 32 random bytes) and `APPLICATION_BLIND_INDEX_KEY` (base64 of at least 32), or they fail to start; never change or lose the master key, nothing encrypted can be read without it.
- Prod: run `make vault-update` (generates `vault_email_code_secret`, `vault_subject_master_key` and `vault_blind_index_key`; the deploy refuses to run without the last two), then set `vault_postmark_server_token` and `vault_stack_env.EMAIL_DOMAIN_NAME` with `make vault-edit`; the deploy refuses either one unset. The sender is `notifications@<EMAIL_DOMAIN_NAME>`, not the app's domain: verify that domain in Postmark and add its DKIM and Return-Path records in Cloudflare before deploying. The deploy refuses `CHANGE_ME` and `development_token`, which only dev uses: it logs every email, codes included, instead of sending it.
- Prod: after the vault steps, run `make deploy v=0.17.0` from this checkout first, so the database restarts once with `monolith-mariadb-users-init-v4` (the grants, and the backup user's read access to the key schemas) and `monolith-mariadb-tuning-v4` (`binlog_ignore_db`, which keeps the keys out of the 30-day binlog backups); 0.18.0 must not start before that restart. A self-hosted or dev database needs the grants by hand (`deployment/dev/db/init.sql`).
- Prod: after deploying 0.18.0, run `make infra tags=backup` (`backup-script-v3`, a key dump every 5 minutes kept 7 days) and check that `/srv/backups/bookk/keys/` gets a file within 5 minutes, then `make infra tags=monitoring` (`prometheus_alerts_cfg-v9`, new alerts `KeyBackupMissing` and `PersonalDataKeyMissing`).
- Prod restores now take the keys over SSH from the backup node: `backup-restore.sh sql`/`drill` need `--keys-from "$(scripts/backup-keys-source.sh)"` (`make restore-drill` passes it) or `--without-keys`, and `make fetch-backups` no longer copies `keys/`; see Restoring prod in `deployment/ansible/README.md`.
- Prod: deploy nginx (`make infra tags=nginx`) for the new rate limits and upstream keepalive.
- Prod: SSH and the VPN now refuse Ukrainian addresses; run `make infra tags=geoblock` from outside Ukraine, since the run refuses to cut off a connection from there and changes nothing.

## 0.17.0

Changes since `monolith/0.16.1`. A GDPR release (real erasure, data export, legal document acceptance, retention, backups) that also closes instant-booking and passkey holes; older apps can no longer sign up, book instantly, delete clients or delete their account until they update.

### Fixed

- **The monolith couldn't verify service quote tokens.** `/jwks.json` now serves both auth's and business's keys, and quotes have their own audience (`<domain>/service-quote`). Quotes fetched before the deploy fail with 400 `SERVICES_VALIDATION_FAILED` (300014); fetch a new one.
- **An access token without valid account claims got 500.** It now gets 401.
- **Notifications couldn't store a device shared by several accounts, and replaying a device failed.** Devices are keyed by `(auth_id, device_uuid)` (notifications `V4`); updating a device outside the caller's account returns 404.
- **Swagger was missing request bodies and most responses.** Restored by Kotlin 2.4.21. The notification settings update body is now `NotificationSettingsUpdate`, with the same wire format.
- **Account deletion didn't erase the person from appointments.** Their name, phone, email, note and account are now cleared on all their appointments, including ones linked to them later (`BusinessEvent.ClientLinked`, replacing `ClientMerged`), and requests where they are client or employee are deleted. A booking from a deleted account returns 404.
- **Account deletion left the account, its passkeys and devices in auth**, so the person could sign in again. They are now deleted.
- **A deleted user's upcoming appointments stayed booked.** As client they are cancelled ("User deleted their account") and the employee is notified (`AppointmentEvent.CancelledForDeletedClient`); as employee they are cancelled ("Employee deleted their account") and the client is notified (`AppointmentEvent.Cancelled`). Reassigning instead is #137.
- **Anyone could book an instant appointment into any business at any price.** See the new instant booking under **Changed**.
- **Approving a request or rescheduling could take a slot that was just booked.** A reschedule whose appointment changed meanwhile now gets 409 `TRANSACTION_CONFLICT` (900001); retry with fresh data.
- **Account deletion accepted any account's passkey.** It now needs an action confirmation token (see **Changed**). Its documentation now says 204, which it always returned.
- **Deleting a client left them on the business's appointments.** Their upcoming appointments are now cancelled ("Client was removed by the business"), the rest show "Deleted Client", their requests are deleted, and the employee and the client are notified. Clients deleted earlier need **Upgrade** step 9.
- **Clients never got approval, rejection or cancellation notifications.** The events now carry the client's own account as `clientUserId`; a client without an account gets none.
- **Device language changes and every notification failed on each delivery.** Both work again.
- **An event that failed every attempt was retried forever.** It is now parked in `exhausted_event`.
- **The API documentation listed wrong auth error codes.** It now shows the codes the server always sent: `EMAIL_EXIST` 1 to `UNABLE_TO_GENERATE_REGISTRATION_CHALLENGE` 10.
- The new-request email to an employee no longer shows the business address.
- Passkey requests no longer log `Allowed origin is not a valid URL` for each Android origin.

### Added

- **`GET /api/appointments/{id}`** returns one appointment to a caller with the appointments view grant; otherwise 404, or 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034) for a suspended employee.
- **Passkey action confirmation.** `POST /api/auth/passkey/confirm_action` turns a fresh assertion of the caller's own passkey into a single-use 2-minute `ActionConfirmationToken` for one action (`DELETE_CLIENT`, `EXPORT_PERSONAL_DATA`, `EXPORT_BUSINESS_DATA`, `DELETE_ACCOUNT`), business and target (the nil UUID and the caller's id for personal actions). New error 422 `PASSKEY_NOT_OWNED` (11). See `docs/operations/authorization/action-confirmation.md`.
- **Legal documents.** `GET /api/user/legal` (public) returns the privacy policy and terms of service versions in effect, `GET /api/user/me/legal` the caller's acceptances, and `POST /api/user/me/legal` (`AcceptedLegalDocuments`) accepts them; an unknown or not yet effective version is 422 `LEGAL_DOCUMENT_VERSION_UNKNOWN` (100003). The operator publishes versions (`docs/legal-documents.md`).
- **Personal data export.** `POST /api/user/export` (`DataExportRequest` with an `EXPORT_PERSONAL_DATA` token) starts it, `GET /api/user/export` reports `DataExport`, and `GET /api/user/export/download` returns `bookk-personal-data.json`, kept 72 hours. Errors: 403 `USER_ACTION_CONFIRMATION_INVALID` (100005), 429 `DATA_EXPORT_TOO_FREQUENT` (900002) for a second export within a day. An `ACCOUNT` notification says when it is ready. See `docs/data-export.md`.
- **Business data export, owner only.** The same three routes under `/api/business/{businessId}/export` with an `EXPORT_BUSINESS_DATA` token return `bookk-business-data.json`. Anyone else gets 404; a bad token 403 `BUSINESS_ACTION_CONFIRMATION_INVALID` (200040).
- **Client retention per business.** `Business.clientDataRetentionMonths` (`@ProtoNumber(14)`, default 36), set through `BusinessUpdateModel.clientDataRetentionMonths` (`@ProtoNumber(10)`, `null` keeps it); outside 12 to 120 is 422 `BUSINESS_CLIENT_DATA_RETENTION_OUT_OF_RANGE` (200041). The daily `business-deleteInactiveClients` deletes clients inactive for longer, never one with an upcoming appointment.
- **Accounts unused for 3 years are deleted**, after warnings 60, 30 and 7 days ahead (`auth-handleDormantAccounts`, a new `ACCOUNT` notification the user can't turn off). An owner is kept while another member of their business is active.
- **Expired data is deleted on a schedule:** requests 60 days after their slot ended, deletion tombstones after 60 days, parked events after 30 days.
- **Erasures survive a backup restore.** Account and client deletions are recorded (`authorization.erased_account`, `business.erased_client`, kept 60 days) and run again after a restore by `auth-reapplyErasures` and `business-reapplyErasures`.
- **Parked events are replayed** on every start, or within a minute of `UPDATE <schema>.exhausted_event SET replay_requested = TRUE WHERE original_topic = '<topic>'`. A row that can't be replayed is logged as `Cannot replay a parked event` and must be handled by hand. See `docs/exhausted-events.md`.
- **The `EventsExhausted` alert** (critical) fires while any event is parked, from `events_exhausted{consumer_group, topic}`.
- **Encrypted backups with 30 days of point-in-time recovery** (a nightly dump plus the binary log every 5 minutes, in `/srv/backups/bookk`), with the `BackupDumpMissing` and `BinlogShippingStalled` alerts. See Backups in `deployment/ansible/README.md`.
- **Notifications in Polish.** `Language.PL` (`@ProtoNumber(2)`), picked for an `Accept-Language` starting with `pl`.

### Changed

- **Sign-up requires accepting the legal documents in effect.** `VerifyAccountCreationRequest.acceptedDocuments` (`@ProtoNumber(5)`) is required: 422 `LEGAL_DOCUMENTS_NOT_ACCEPTED` (100004) if a version is missing or outdated, 400 if the field is absent, so older apps can't sign up.
- **Instant booking takes `InstantAppointmentDraft`** (`businessId` 1, `employeeId` 2, `services` 3, `date` 4, `note` 5, `offerToken` 6, `clientId` 7) instead of an `Appointment`, for an existing client of the business and with a quote token. The appointments update grant books any employee, the view grant only oneself. `INSTANT_APPOINTMENT_TO_OTHER` (300015) is removed. New errors: 400 `PRICE_CHANGED` (300013), `DURATION_CHANGED` (300017), `SERVICES_VALIDATION_FAILED` (300014); 422 `QUOTE_TOKEN_ALREADY_USED` (300016), `BUSINESS_EMPLOYEE_SUSPENDED` (200033), `BUSINESS_QUOTE_SERVICE_NOT_FOUND` (200013), `BUSINESS_QUOTE_EMPTY_SERVICE_LIST` (200014); 404 `BUSINESS_EMPLOYEE_NOT_EXISTS` (200024), `BUSINESS_CLIENT_NOT_EXISTS` (200006); 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED` (200034). Older apps get 400.
- **Account deletion takes `DeleteAccountRequest(confirmationToken)`** (`@ProtoNumber(3)`, a `DELETE_ACCOUNT` token) instead of `VerifyDeleteAccRequest`; otherwise 403 `ACTION_CONFIRMATION_INVALID` (12).
- **Deleting a client takes `DeleteClientRequest(confirmationToken)`** (a `DELETE_CLIENT` token); otherwise 403 `BUSINESS_ACTION_CONFIRMATION_INVALID` (200040).
- **Only the owner can delete a client with an account**; an employee with the delete grant gets 404.
- **Appointments are locked 7 days after they end.** Changing them then fails with 422 `APPOINTMENT_EDIT_WINDOW_CLOSED` (300026).
- **Outcomes can be corrected within those 7 days; cancellation is final.** Completed and no-show appointments can be edited, rescheduled, cancelled or switched, and repeating completion or no-show changes nothing. Changing the date or employee needs a future slot and reopens the appointment as `SCHEDULED`. `ALREADY_COMPLETED` (300006) and `MARKED_NO_SHOW` (300019) are no longer returned.
- **Automatic completion runs after the appointment's end day in the business's timezone.**
- **New status `AppointmentStatus.UNRESOLVED`** (`@ProtoNumber(4)`) for appointments still scheduled 7 days after they end.
- **`Appointment.userId` and `AppointmentRequest.userId` are renamed `initiatorUserId`** (same `@ProtoNumber(2)`).
- **`ClientSnapshot.userId` (`@ProtoNumber(5)`) is the client's own account**, resolved by the server; existing appointments, all booked by staff, have none.
- **Account deletion deletes the person's client and employee rows** in business instead of anonymizing them, and sets the nil UUID wherever their appointments or kept requests pointed to them.
- **Device events carry the account**: `AuthEvent.DeviceLanguageUpdated.authId` (5) and `DeviceDeleted.authId` (4). Events without it are parked.
- **`/api/<service>/internal/openapi` is removed**; use Swagger UI at `/api/<service>/internal/swagger`.
- Lettuce is 7.9.0 (was 6.4.0); Gradle dependencies moved to the modules that use them. No behavior change.

### Deployment

- **Release the app update first.** Older apps can't decode `UNRESOLVED` and can't sign up, book instantly, delete a client or delete their account.
- **Don't run old and new tasks side by side.** The old version can't read status `4` or account-scoped devices, appointments `V10` renames a column it reads, and the internal user creation contract changed. Stop the old task before starting the new one, outside busy hours.
- **Migrations:** appointments `V10` (`user_id` renamed `initiator_user_id`, `client_user_id`, indexes, `deleted_user`, `deleted_client`); authorization `V4` (`last_active_at`, dormancy stage, `erased_account`); user `V5` (`legal_document_version`, `legal_document_acceptance`, `data_export`); business `V17` (`client_data_retention_months`, `client.last_activity_at`, `erased_client`, `data_export`); notifications `V3` and `V4` (device uniqueness). Every schema gets `exhausted_event.replay_requested`.
- **`BusinessEvent.ClientMerged` is removed.** Check none is pending: `SELECT COUNT(*) FROM business.outbox_event WHERE topic = 'business.client_merged'` and the same `original_topic` count in `appointments.exhausted_event`.
- **The first start replays every parked event and deletes expired data.** Delete stale notification events first (`SELECT original_topic, createdAt FROM <schema>.exhausted_event ORDER BY createdAt`), and count what goes: requests older than 60 days, parked events older than 30 days. No client or account is deleted for inactivity, since existing rows start counting at the migration.
- **Public traffic goes through Cloudflare.** Restrict 443 to Cloudflare's ranges. nginx takes the client address from `CF-Connecting-IP`, and `make infra tags=nginx` fails when Cloudflare's ranges change: regenerate with `scripts/cloudflare-real-ip.sh` and update the firewall.
- **Certificates are issued through Cloudflare DNS** (vault `CLOUDFLARE_DNS_API_TOKEN`, replacing `HOSTINGER_API_KEY`).
- **nginx reloads instead of restarting** when only `templates/` or `static/` change. The swarm configs `nginx-v47`, `android_well_known-v3`, `ios_well_known-v5` and `acme_sh_hostinger_dns-v1` are unused; the `identity.` host is removed.
- **WireGuard's endpoint is the manager's IP** (`VPN_ENDPOINT`) and every swarm node joins the VPN (`vpn_client`, `vpn_address` per host, replacing `vpn_host_client`). Run `tags=vpn` without `--limit`.
- **New database users and binary log:** `backup` and `nocodb_writer` (insert into `user.legal_document_version` only), `monolith-mariadb-users-init-v3`, `monolith-mariadb-tuning-v3`. Commit the vault after `make vault-update` before tagging, or the deploy fails.
- **NocoDB reads only the tables listed in `users-init.sql.j2`**: nothing in `authorization`, no outbox, parked events, keys, invitations or tombstones.
- **New configs:** `prometheus_alerts_cfg-v8`, `grafana_dashboard_infrastructure-v2`.
- **New environment variables:** the monolith needs `APPLICATION_APPOINTMENTS_SERVICE_HOSTNAME` and `APPLICATION_NOTIFICATIONS_SERVICE_HOSTNAME` (set by the deploy playbook); standalone auth and user need `APPLICATION_BUSINESS_SERVICE_HOSTNAME`, standalone business `APPLICATION_APPOINTMENTS_SERVICE_HOSTNAME`.
- **`make migration-rehearsal`** runs the checkout's migrations on a restored backup and lists changed row counts.
- **Rolling back to 0.16.1** needs Polish devices set to English first (`UPDATE … SET language = 0 WHERE language = 2` on `authorization.auth_device` and `notifications.device`), and status `4` and multi-account device rows handled.
- `deployment/prod/.env.example` is removed; the vault lists every value.
- A data export over 16 MB gzipped ends `FAILED`.

### Upgrade

1. Set up backups (Setting it up under Backups in `deployment/ansible/README.md`): key pair, `make vault-update`, `make infra tags=swarm`, `make deploy v=0.16.1` (one database restart), `make bootstrap tags=backup`, `make infra tags=monitoring`, `make fetch-backups && make restore-drill`. Commit the vault and public key before tagging.
2. Create a Cloudflare API token (Zone Read, DNS Edit), `make vault-update`, set `CLOUDFLARE_DNS_API_TOKEN` with `make vault-edit`.
3. Move DNS to Cloudflare with proxied records and restrict 443 to `https://www.cloudflare.com/ips-v4` and `ips-v6`. Don't add a DNS-only `vpn.` record.
4. `make infra tags=vpn` without `--limit`, then re-import every device's config from `deployment/ansible/vpn-clients/`.
5. `make infra tags=nginx` (restarts nginx once and issues a new certificate).
6. `make fetch-backups && make migration-rehearsal` from the release checkout. It must list exactly six new, empty tables (`appointments.deleted_client`, `appointments.deleted_user`, `authorization.erased_account`, `business.erased_client`, `user.legal_document_acceptance`, `user.legal_document_version`); anything else stops the release.
7. Deploy the monolith without overlap (see **Deployment**).
8. Reconcile parked device events by account (`docs/exhausted-events.md`): check that a parked `DeviceCreated` still exists in authorization, apply old `DeviceDeleted`/`DeviceLanguageUpdated` rows by hand, then delete only the reconciled rows.
9. Erase clients deleted before this release. Check first, as the `monolith` user:
   ```sql
   SELECT a.business_id, a.client_id, COUNT(*) FROM appointments.appointment a
   LEFT JOIN business.client c ON c.id = a.client_id AND c.business_id = a.business_id
   WHERE c.id IS NULL GROUP BY a.business_id, a.client_id;
   ```
   Rows of a client who still exists (a lost `ClientMerged`) need moving by hand. If all are deleted clients, run once (safe to repeat, sends no notifications):
   ```sql
   UPDATE appointments.appointment a
   LEFT JOIN business.client c ON c.id = a.client_id AND c.business_id = a.business_id
   SET a.status = 2, a.cancellation_reason = 'Client was removed by the business', a.updatedAt = NOW(6)
   WHERE c.id IS NULL AND a.status = 0 AND a.date_start > NOW(6);

   UPDATE appointments.appointment a
   LEFT JOIN business.client c ON c.id = a.client_id AND c.business_id = a.business_id
   SET a.client_name = 'Deleted Client', a.client_phone = NULL, a.client_email = NULL, a.client_user_id = NULL
   WHERE c.id IS NULL;

   DELETE FROM appointments.appointment_request
   WHERE NOT EXISTS (
     SELECT 1 FROM business.client c
     WHERE c.id = appointment_request.client_id AND c.business_id = appointment_request.business_id
   );
   ```
10. Restart the database once outside busy hours (`docker --context swarm-manager service update --force monolith_database`) to apply the grants on the legal document tables. In NocoDB, delete the `authorization` source, sync the other four, and add a `user` source as `nocodb_writer` (SSL on, password from `make vault-view`).
11. Once the privacy policy and terms of service are live, insert their versions through the `nocodb_writer` source (`docs/legal-documents.md`). From then on sign-up must accept them, and a version can't be changed after insert, so check the link first.

## 0.16.1

Changes since `monolith/0.16.0`. A patch release: the app survives a database restart. No API changes and no migrations.

### Fixed

- **The app waits for the database instead of crashing at startup.** When MariaDB restarts, its name `monolith.database` doesn't resolve until it is back, because the database service uses `endpoint_mode: dnsrr`. An app that started in that window exited at once with `UnknownHostException`, and Swarm stopped restarting it after three quick failures. Now `createDatabase` retries while the database can't be reached: unknown host, refused, reset or timed-out connection. It waits 1 s, 2 s, 4 s, 8 s, then every 10 s, about 3 minutes in total, and logs `Database unreachable (…), retrying in …` on each attempt. A rejected login or an unverifiable certificate still fails immediately.

### Deployment

- **The app's restart policy no longer gives up during a database outage.** `monolith` now restarts after 10 s and stops only after 5 restarts within 10 minutes (it was 3 within 120 s). Since each start waits up to about 3 minutes for the database, an outage of any length causes at most 3 restarts in 10 minutes, so Swarm keeps trying. An app that crashes right away for another reason (bad configuration, a failed migration) still stops after 5 quick restarts. The other services in the stack keep their policy.

### Upgrade

1. Deploy the monolith. If a failed update left `monolith_monolith` rolled back (`docker service inspect monolith_monolith --format '{{.UpdateStatus.State}}'` shows `rollback_…`), its spec may still be on `operational` only. A forced update or restart can't reach the database from there; the deploy replaces the whole spec.

## 0.16.0

Changes since `monolith/0.15.11`. A minor release: a new route, new rejection rules and a schema change. Existing requests keep working, but some writes that used to succeed are now rejected (see **Changed**), so clients should handle the new errors.

### Added

- **Clients can be imported in bulk.** `POST /api/business/{businessId}/clients/import` creates up to 500 detached clients at once, for example from the phone book; a larger list goes in several requests. Valid entries are created, and the others come back in `rejected` with their position in the request and the error code a single create would return (`BUSINESS_CLIENT_NAME_VALIDATION_ERROR` 200005, `BUSINESS_CLIENT_MISSING_CONTACT_INFO` 200025, `BUSINESS_CLIENT_EXISTS` 200004). A request with more than 500 entries is rejected with `BUSINESS_CLIENT_IMPORT_TOO_LARGE` (200039). The body has no `userId`, so an import only creates detached clients.

### Changed

- **A phone or email belongs to at most one client per business.** Before, only the phone was checked, and only by a lookup, so two requests at the same time could both pass. Unique indexes now cover phone and email, across detached and integrated clients. Creating or updating a client with an email another client of the business already has is now rejected with `BUSINESS_CLIENT_EXISTS` (200004), whose message is now "Client with this phone or email already exists". Emails compare ignoring case.
- **A business contact becomes the app user's client record.** A detached client is a placeholder until that person uses the app. On a user's first booking with a business, the detached client holding their email, or else their phone, is taken over: it keeps its id, its booking history and the business's notes, and gets the user's account and profile details. Any other detached client holding their phone or email is the same person twice: it is deleted and its appointments and requests move to the kept client (new event `BusinessEvent.ClientMerged`). A profile change to a phone or email that a detached client of the business already has is merged the same way. Phones and emails are not verified yet, so whoever puts a contact's phone or email in their profile takes that contact over.
- **A business can only create detached clients.** `POST /api/business/{businessId}/clients` ignores `userId` in the body; before, a business could link a client to any account it named, with whatever name and contacts it typed. A client is linked to an app user only by that user's own first booking with the business. Creating a client never looks the phone or email up among app users, so it reveals nothing about who has an account.
- **A phone belongs to at most one user.** Updating the profile with a phone or email another account already uses is rejected with the new `USER_CONTACT_TAKEN` (100002); a duplicate email used to fail with a 500. A blank phone now clears it.

### Deployment

- **The database and the cache have their own network.** MariaDB and Valkey moved from `operational` to a new encrypted overlay, `storage`, which only the app, the two exporters and NocoDB join. Before, every container on `operational` could reach them, including nginx and the VPN stack, and needed only a password.
- **The app connects to MariaDB over verified TLS.** Flyway and the connection pool connect with `sslMode=verify-full`. MariaDB 11.8 generates its own certificate, and the driver verifies it against the login password, so there are no certificates to manage. MariaDB now refuses unencrypted connections (`require_secure_transport`, config `monolith-mariadb-encryption-v2`), and `database-exporter` connects with `--tls.insecure-skip-verify`.

- **Migrations.** Business `V16` turns blank client phones and emails into `NULL` and adds the unique indexes `client_business_id_phone_unique` and `client_business_id_email_unique`. User `V4` turns blank phones into `NULL`, trims the rest and adds `profile_phone_unique`. Both run when the monolith starts and fail on existing duplicates, which stops the deploy.
- **Dev only:** IntelliJ no longer flags every opt-in after a Gradle sync. The build derived the opt-ins from built jars, which sync never produces, so the IDE imported none; it now reads them from the resolved dependency graph. Gradle builds are unchanged.

### Upgrade

1. Before deploying, check for duplicates that would stop the migrations. Each query must return no rows:

   ```sql
   SELECT business_id, phone, COUNT(*) FROM business.client WHERE TRIM(phone) <> '' GROUP BY business_id, phone HAVING COUNT(*) > 1;
   SELECT business_id, email, COUNT(*) FROM business.client WHERE TRIM(email) <> '' GROUP BY business_id, email HAVING COUNT(*) > 1;
   SELECT TRIM(phone), COUNT(*) FROM user.profile WHERE TRIM(phone) <> '' GROUP BY TRIM(phone) HAVING COUNT(*) > 1;
   ```

2. `make infra tags=swarm` creates the `storage` network. The monolith deploy fails until it exists.
3. Deploy the monolith. The new config restarts the database once, so expect a few seconds without the database. The migrations run as it starts.
4. `make infra tags=admin` moves NocoDB onto `storage`.
5. In NocoDB, turn on SSL for each MariaDB source. Until then the admin panel can't read the database, since plaintext connections are refused.

## 0.15.11

Changes since `monolith/0.15.10`. A patch release: there are no API, wire-format or schema changes, so clients need no update.

### Fixes

- **`ContainerHighMemoryUsage` no longer fires on page cache.** The alert divided `container_memory_usage_bytes` by the container's memory limit. That metric includes file cache, which the kernel reclaims before it kills a container, so services that read a lot of files (MariaDB, Loki, Prometheus) looked close to their limit while they were safe. The alert now uses `container_memory_working_set_bytes`, usage minus inactive file cache, the same figure `docker stats` shows. The rules config is now `prometheus_alerts_cfg-v6`.

### Changed

- **Every scheduled job name starts with its service's name.** The monolith runs all services' jobs in one scheduler, and log lines only named the job. Auth's key rotation, for example, was plain `rotateSigningKeys`, next to `business-rotateSigningKeys`. The jobs are now:

  | Service | Jobs |
  |---|---|
  | auth | `auth-rotateSigningKeys`, `auth-deleteInactiveDevices` |
  | business | `business-rotateSigningKeys`, `business-deleteDayOffsInThePast`, `business-expireEmployeeInvitations`, `business-deleteProcessedEmployeeInvitations` |
  | appointments | `appointments-markAppointmentsAsCompleted`, `appointments-deleteOutdatedRequests` |

  Job names appear only in logs (`Scheduled job '<name>' failed`), so the jobs run as before. A saved Loki query that matches an old name needs the new one.

### Deployment

- **Released issues are marked on the project board.** After a successful `Publish monolith` run (published and deployed), the new `Mark Released Issues` workflow moves this repository's issues from **Done** to **Released** on `bookkme-board` and comments the release tag on each one. A rollback through `Deploy monolith` doesn't trigger it. A missed run can be started by hand with the tag. It uses the `PROJECT_TOKEN` secret.
- **Dev only:** `rollout.sh` and `rollout-monolith.sh` now build images for the local Docker daemon's architecture (`-Djib.from.platforms=linux/<arch>`). Before, Jib always built `linux/amd64`, which ran under emulation on Apple Silicon. Both scripts also switch to the `default` Docker context before building, not after, so an image is never built and loaded on the prod manager while the `swarm-manager` context is active. The CI publish workflows still build `linux/amd64`.

### Upgrade

1. `make infra tags=monitoring` deploys the corrected alert. Deploys never run the infra playbook, so the monitoring stack only changes when you run it by hand.
2. Merge to `main` before pushing the tag. `workflow_run` fires only from the workflow file on the default branch, so `Mark Released Issues` won't run for this release otherwise.
3. Push the tag `monolith/0.15.11`. On its first run the workflow moves every issue currently in **Done** to **Released** (43 at the time of writing), including issues shipped in earlier releases. To keep the comment accurate, move those to **Released** by hand first.

## 0.15.10

Changes since `monolith/0.15.9`.

### Fixes

- **Passkeys from the re-signed Android app work again.** The Android app now ships with new signing certificates. Passkey registration and sign-in check the app's certificate against the relying party's `android:apk-key-hash:` origins (`RelyingPartyFactory.kt`), and those still listed the old certificates. They now list the new ones, and the old hashes are gone: an app build signed with the old certificates can no longer register or use a passkey.

### Deployment

- **Digital Asset Links updated.** `android_well_known.json` lists the new certificate fingerprints for `me.bookk.android` and `me.bookk.android.dev`. The `me.bookk.android.stage` entry is removed. The swarm config is now `android_well_known-v3`.
- **cAdvisor moved to `ghcr.io/google/cadvisor:v0.60.4`** (was `gcr.io/cadvisor/cadvisor:v0.52.0`). The nodes' Docker 29 uses the containerd image store. On it the old cAdvisor exported no per-container labels, which left every container panel and alert empty.
- **Dev only:** nginx config now depends on the mode. `rollout.sh` uses `nginx.conf` (one upstream per microservice). `rollout-monolith.sh` uses the new `nginx-monolith.conf`, which routes all of `/api/` and the JWKS to `monolith.service`. To bring the environment up by hand for the monolith, set `NGINX_CONF=nginx-monolith.conf`.

## 0.15.9

A patch release that fixes the database running out of connections while the app is idle, and gives NocoDB and Dozzle working logins. There are no API, wire-format or schema changes, so clients need no update.

### Fixed

- **MariaDB no longer runs out of connections when the app is idle.** The app reached MariaDB through a swarm virtual IP, which silently forgets a TCP connection after 15 minutes without traffic. Idle pool connections broke on the app's side while MariaDB kept each one open for 8 hours (`wait_timeout`), until `max_connections` (151) was full. Every pool then failed with `1040 Too many connections` (`Connection is not available … total=0`), preceded by `Failed to validate connection … closed connection` warnings. Three changes, each enough on its own:
  - the connection pools ping idle connections every 5 minutes (HikariCP `keepaliveTime`);
  - the `database` service runs with `endpoint_mode: dnsrr`, so `monolith.database` resolves straight to the container;
  - MariaDB closes a connection idle for 10 minutes (`wait_timeout = 600`, config `monolith-mariadb-tuning-v2`).

  An idle monolith holds 50 connections (5 schemas × pool size 10), so the Grafana **Connections** panel should now sit at about 33%.
- **Dozzle login no longer loops.** Dozzle runs one task per node behind a virtual IP. Each task generated its own session key, so a login made on one task was rejected by the next. All tasks now share `vault_dozzle_session_secret`, and the image is pinned to `amir20/dozzle:v11.3.1` instead of `latest`.

### Added

- **Read-only NocoDB access to the database.** MariaDB gets a `nocodb_reader` user with `SELECT` on the five schemas only, limited to 20 connections. NocoDB's super admin is created from `NOCODB_ADMIN_EMAIL`/`NOCODB_ADMIN_PASSWORD`, telemetry is off, and `NC_ALLOW_LOCAL_EXTERNAL_DBS=true` lets NocoDB add the database at `monolith.database:3306`, an address on the private overlay network. Add one source per schema in the NocoDB UI, logging in as `nocodb_reader`.

### Changed

- The MariaDB `--init-file` secret is renamed from `monolith-mariadb-exporter-init-v1` to `monolith-mariadb-users-init-v1` (template `users-init.sql.j2`). It still creates the `exporter` user, now together with `nocodb_reader`.

### Upgrade

1. `make vault-update` generates `vault_monolith_db_nocodb_password`, `vault_dozzle_session_secret` and `NOCODB_ADMIN_PASSWORD`. Then `make vault-edit` and set `NOCODB_ADMIN_EMAIL`.
2. `make infra tags=orchestrator,admin` redeploys Dozzle and NocoDB. Deploys never run the infra playbook, so these two stacks only change when you run it by hand.
3. Push the tag `monolith/0.15.9`.
   - MariaDB restarts once: its init secret, tuning config and endpoint mode all change. Expect a few seconds without a database.
   - If `docker stack deploy` refuses to change `database` from the virtual IP to `dnsrr`, run `docker service rm monolith_database` and deploy again. The data lives on the `database_volume` volume and is kept.
4. If prod is already failing with `Too many connections` before the deploy, run `docker service update --force monolith_database`. Restarting MariaDB drops the abandoned connections, and the pools recover by themselves.

## 0.15.8 — first public release

The first public release of the Bookk backend: an appointment-booking platform for small businesses. Clients find a business, request or book a time slot and get notified. Owners and their staff manage services, employees, clients, working hours and bookings.

This release ships as a single **monolith** image, `ghcr.io/nocturneproperties/bookkme-server:0.15.7`. The five services it is made of (authorization, user, business, appointments, notifications) are also published as standalone images for split deployments.

### Accounts and sign-in

- Passwordless accounts: sign up and sign in with **passkeys** (WebAuthn). No passwords are stored.
- Several passkeys per account: list, add and delete them.
- Short-lived JWT access tokens with refresh tokens, issued per device session. Signing out ends the device's session.
- Signing keys rotate automatically every day. A retired key stays valid for 7 days, so tokens already issued keep working.
- Devices inactive for 30 days are removed automatically.
- Account deletion. Deleting an account also removes the user's profile, business data, appointments and notification targets in every service.

### User profile

- View and edit your profile (name, contact details).
- Send a contact form to the Bookk team.

### Businesses

- Create a business and edit its details, currency, working schedule and days off. Past days off are cleaned up automatically.
- Pick which business your dashboard shows when you belong to more than one.
- Every price in a business uses the business currency. Service prices are converted to it, and the currency can no longer be changed once the business has services.

### Services

- Services with price and duration, organised into service groups.
- Signed **price quotes** for a selection of services. A quote token is used once, at booking time, so the client pays the price they were shown.

### Employees and permissions

- Invite employees with a single-use **invite code**. Codes expire after 7 days and can be revoked.
- Fine-grained permissions per resource (business, employees, clients, services, appointments), with view, update and delete granted separately.
- An employee can manage their own appointments with view-only access to appointments.
- Suspend and reinstate an employee: a suspended employee keeps their account but loses all access to the business until reinstated.

### Clients

- Client list per business: create, edit and delete clients.
- Clients who use the app are linked to their Bookk account, so they see every business they book with.

### Appointments

- Turn on appointments for a business and configure them: time zone, weekly schedule, break between appointments, a note shown to clients, automatic approval and automatic completion.
- **Booking requests**: clients request a slot, and the business approves or declines it. With automatic approval, the request becomes an appointment right away. Clients can cancel their own pending requests, and requests whose slot has passed are cancelled automatically.
- **Instant appointments**: staff book directly, without a request.
- Reschedule, cancel, complete or mark an appointment as a no-show. With automatic completion on, appointments are marked completed once they end.
- Double booking is prevented: a client can't hold two overlapping bookings at the same business. A slot freed by a cancelled appointment or a declined request can be requested again.
- Daily appointment view and appointment history.
- Prices, employee names and client details on a booking are looked up on the server when the booking is made, never taken from the client app.

### Notifications

- Push notifications (Firebase) for new booking requests, approvals, declines, cancellations and new employees joining a business.
- Per-user notification settings and per-device push tokens.
- Notifications are sent in each device's language. English and Ukrainian are included.

### API

- Every request and response body is ProtoBuf (`application/x-protobuf`).
- The OpenAPI specification is generated from the route definitions.
- Errors carry a stable numeric code and a message. Codes are grouped in blocks per service: auth `0…`, user `100000…`, business `200000…`, appointments `300000…`, notifications `400000…`, shared `900000…`.
- A request for a resource the caller has no access to returns **404**, the same as a resource that doesn't exist, so the API never confirms that a resource exists. A suspended employee gets **403** (`BUSINESS_EMPLOYEE_ACCESS_SUSPENDED`).
- Writes accept an `Idempotency-Key` header, so a client can retry them safely. A retry that arrives while the first attempt is still running gets **409** instead of running a second time.
- A write that loses a concurrency conflict is retried on the server. If the conflict persists, the response is **409** (`TRANSACTION_CONFLICT`), and the client can retry the request.

### Reliability

- Cross-service events are delivered at least once and handled once per consumer: duplicate deliveries are detected and skipped. Every service that sends events does so through a transactional outbox, so an event is sent only when its change has been saved, and never for a change that was rolled back.
- Failed event handlers are retried through a per-service dead-letter topic.

### Deployment and operations

- Production runs the monolith on Docker Swarm with one MariaDB (one schema per service) and one Valkey cache. Events stay inside the process, so production needs no Kafka.
- Provisioning and deployment are scripted with Ansible (`deployment/ansible/`). Pushing a `monolith/<version>` tag builds, publishes and deploys the image. Earlier versions can be redeployed with the same playbook to roll back.
- Database schema changes are applied by Flyway migrations at startup.
- Monitoring: Prometheus, Grafana dashboards, alerting, and centralised logs (Alloy → Loki). The database and the cache are monitored as well.
- Admin access to infrastructure goes through a WireGuard VPN.

### License

Bookk is source-available under the **Functional Source License 1.1, ALv2 Future License** (`FSL-1.1-ALv2`). An [additional permission](LICENSE-SELF-HOSTING.md) lets you self-host Bookk to take bookings for your own business. Offering it to other businesses is not allowed. Each version becomes available under the Apache License 2.0 two years after its release. See [`LICENSE`](LICENSE) and the [README](README.md#license) for details.
