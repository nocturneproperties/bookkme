# Scheduled (recurring) jobs

Background operations that run on a fixed interval instead of being
triggered by an HTTP request or a Kafka event. Each microservice that has
recurring work exposes an `Application.register<Svc>Jobs(scheduler: SchedulerConfiguration)`
function in its `<Svc>Microservice.kt` that registers one or more
`job(name, interval) { ... }` blocks, resolving each operation from the
service's Koin scope. The standalone `main()` calls it inside
`install(Scheduler) { ... }`; `MonolithServer` installs a single
`Scheduler` whose `registerMonolithJobs` calls every service's
`register<Svc>Jobs` into the same configuration, so job
names must be unique across all services, not just within one. Every job
name therefore starts with its service's name constant and a dash
(`"$AUTH_SERVICE_NAME-rotateSigningKeys"` → `auth-rotateSigningKeys`, next to
`business-rotateSigningKeys`), which `MonolithJobsTest` enforces.

## How the scheduler works

- `Scheduler` (`library/scheduler/src/main/kotlin/library/scheduler/SchedulerPlugin.kt`) is a Ktor
  application plugin. It starts a `JobRunner` on `ApplicationStarted` and cancels it on
  `ApplicationStopping`.
- Each registered job runs on its own coroutine (`Dispatchers.Default` by default), waits
  `initialDelay` (zero unless specified), then loops: run the job's `action`, wait `interval`,
  repeat.
- A job that throws is caught and logged (`Scheduled job '<name>' failed`) by the runner; the
  loop is **not** broken — the job simply retries on its next tick after `interval`.
- A successful run is logged as one DEBUG line, `Scheduled job '<name>' completed in <duration>`,
  so production (INFO) shows only failures. A frequent job that almost always finds nothing to do
  registers with `logSuccessfulRuns = false` and logs only its failures (`auth-handleRequestedDeletions`,
  `auth-reapplyErasures`, `auth-announceAccountRecovery`,
  `business-reapplyErasures`, `user-announceLegalDocuments`); `<Svc>JobsTest` checks which jobs do.
- Job names must be unique per `Scheduler` installation (enforced at registration).
- **No distributed lock.** If a microservice runs with more than one replica, every replica runs
  every job on its own schedule — jobs must be safe to run concurrently/redundantly (all current
  jobs are idempotent deletes/updates keyed on a time cutoff, so redundant runs are harmless).
- Operations invoked by a job still go through `transactionManager.transaction { }` like any other
  operation, so a mid-job failure rolls back cleanly; see the invoked operation's own error cases
  for what "failure" can mean (in practice: infra errors only — none of the jobs below have
  business error cases, since they take no caller input to validate).

## Appointments service

Registered in `registerAppointmentsJobs` (`AppointmentsMicroservice.kt`).

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `appointments-markAppointmentsAsCompleted` | 5 minutes | `MarkAppointmentsCompleted` | Marks expired scheduled appointments `UNRESOLVED`, then automatically completes eligible appointments after their business-local end day, in one `READ_COMMITTED` transaction. See [Appointment finalization](#appointment-finalization). |
| `appointments-deleteOutdatedRequests` | 1 hour | `DeleteOutdatedRequests` | `AppointmentRequestDataSource.cancelOutdated(now)` in a `READ_COMMITTED` transaction (record locks only, so the scan doesn't hold up new, declined or approved requests while it writes the events) — locks the pending appointment requests whose slot has passed (`dateEnd < now`), cancels them (stamping `resolved_at` and setting `expired`, which the analytics count as expired requests on that day), and sends `AppointmentEvent.RequestResolved` for each so the employee's devices remove the request's push. |
| `appointments-deleteExpiredRequests` | 1 day | `DeleteExpiredRequests` | `AppointmentRequestDataSource.deleteEndedBefore(now - 60 days)` in a `READ_COMMITTED` transaction: deletes every request whose slot ended more than 60 days ago, whatever its status (pending ones were already cancelled by `deleteOutdatedRequests`, approved ones live on as appointments). Uses the `appointment_request.date_end` index. |
| `appointments-deleteExpiredTombstones` | 1 day | `DeleteExpiredTombstones` | `DeletedUserDataSource.deleteMarkedBefore` and `DeletedClientDataSource.deleteMarkedBefore` with `now - 60 days`, in one `READ_COMMITTED` transaction. 60 days is twice the 30-day backup window, so a restore still finds the tombstones it needs, and longer than parked events live (30 days), so a late `ClientLinked` replayed from `exhausted_event` still finds its tombstone. |
| `appointments-sendReminders` | 1 minute, successful runs not logged | `SendReminders` | Sends the reminders that are due: client reminders, employee 15-minute reminders and employee day summaries, each phase in its own `READ_COMMITTED` transaction, day summaries in batches of 100 businesses. See [Appointment reminders](#appointment-reminders). |
| `appointments-deleteSentReminders` | 1 day | `DeleteSentReminders` | `AppointmentReminderDataSource.deleteSentBefore(now - 1 day)` in a `READ_COMMITTED` transaction: deletes the `appointment_reminder_sent` claims for appointments that started more than a day ago, and the `employee_day_summary_sent` claims and `business_day_summary_done` markers for days before yesterday (UTC). Both are past every reminder window, so nothing is sent twice. |
| `appointments-reportOnboardingStages` | 30 minutes, and at every start | `ReportOnboardingStages` | Counts, in one transaction that only reads, the businesses in `business_has_appointments` that are not demos (`demo` false, see [React to a demo upgrade](appointments/on-demo-upgraded.md)) and that take appointments now (`appointments_enabled`), have a pending or declined request still on file or an appointment their client booked themselves, `initiator_user_id = client_user_id`, which covers approved and automatically approved requests (`booking_requested`), or have any appointment (`has_appointment`), and sets the `onboarding_businesses{stage}` gauge. A request whose slot ended more than 60 days ago is deleted, so a business whose only client bookings were declined long ago drops out of `booking_requested`. No event, no personal data. |

### Appointment finalization

`automaticCompletion` controls end-of-day completion only. For each timezone
used by a business with the setting enabled, `markCompleted(now)` calculates
the start of the current local date with `atStartOfDayIn`. Scheduled appointments
whose `dateEnd` is strictly before that instant become `COMPLETED`, with
`completedBy = SYSTEM`, except those left without an employee by an erased
account (`employee_removed_at` set), which are never counted as a visit
automatically: staff resolve them by hand or they become `UNRESOLVED` below. This handles daylight-saving changes and offsets
without relying on the database's timezone configuration. A visit crossing
midnight belongs to the day it ends; an appointment ending exactly at midnight
belongs to the new day and waits until that day has passed.

The same job first calls `markUnresolved(now - Appointment.EDIT_WINDOW)` for
all businesses. A remaining `SCHEDULED` appointment becomes `UNRESOLVED`
only once more than 7 days have passed since its end. Its `completedBy` stays
null. Expiration runs before completion, so a visit the job missed for more
than a week becomes unresolved even when automatic completion is enabled.
The exact 7-day boundary stays editable. Completed, cancelled, no-show and
already unresolved appointments keep their recorded outcomes.

Staff can correct scheduled, completed and no-show appointments within the
edit window: cancel, reschedule, adjust the price or correct the recorded outcome. Rescheduling reopens
the appointment as `SCHEDULED` and clears its previous completion attribution
and checkout adjustment when its date or employee changes. Detail-only edits
preserve the recorded outcome and checkout. Cancellation is terminal: cancelled
appointments cannot be restored, and staff must create a new booking. `UNRESOLVED` is terminal; every correction is
refused with 422 `APPOINTMENT_EDIT_WINDOW_CLOSED` (300026).

```mermaid
flowchart TD
    Start([Every 5 minutes]) --> Tx[[READ_COMMITTED transaction]]
    Tx --> Now[Capture now once]
    Now --> Expire[AppointmentDataSource.markUnresolved now - 7 days]
    Expire --> Unresolved[Update SCHEDULED rows with dateEnd before cutoff to UNRESOLVED, completedBy null, resolvedAt = now]
    Unresolved --> Complete[AppointmentDataSource.markCompleted now]
    Complete --> Zones[Distinct business timezones where automaticCompletion is enabled]
    Zones --> Day[For each timezone compute the start of today's local date]
    Day --> Update[Update SCHEDULED rows of enabled businesses in that timezone with dateEnd before local day start to COMPLETED, completedBy SYSTEM, resolvedAt = now]
    Update --> Commit([Commit])
    Expire -- infrastructure failure --> Rollback([Rollback and fail job, retry next tick])
    Complete -- infrastructure failure --> Rollback
```

No event is published. The updates are safe to repeat and conditional on the
current status, so a concurrent staff correction is preserved.

## Authorization service

Registered in `registerAuthJobs` (`AuthMicroservice.kt`).

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `auth-rotateSigningKeys` | 1 day | `RotateSigningKeys` (`retireInterval = 7.days`) | Generates a new RSA key pair and inserts it as the active signing key, marks the previously active key `RETIRING`, then deletes any key that has been retired for more than `retireInterval`. |
| `auth-deleteInactiveDevices` | 1 day | `DeleteInactiveDevices` | `DeviceDataSource.deleteInactiveDevices(olderThan = now - 30.days)`, returns each deleted `(authId, deviceUuid)` atomically through `DELETE RETURNING`, then sends `AuthEvent.DeviceDeleted(authId, deviceUuid)` for every deleted association. Other accounts on the same installation are unaffected. |
| `auth-handleScheduledDeletions` | 1 hour | `HandleScheduledAccountDeletions` | Reminds about and erases the accounts whose deletion is scheduled ([Delete account](authorization/delete-account.md)). Lists the `authorization.account_deletion` rows due within 2 days whose account's `deletion_hold` is false and which staff didn't ask to cancel (`deletion_request` isn't `CANCEL`, `getDueBy`); a held account gets no reminder and is never erased, and one put on hold after it was listed is skipped because the locked row no longer matches. Then per account, in its own transaction that locks the `authentication` row first (`lockAccount`, the row [Cancel account deletion](authorization/cancel-account-deletion.md) also locks) and skips the account if its pending row is gone or changed since it was listed: once `deletes_at` has passed it erases through `AccountEraser` (the same code as dormancy and reapply: `erased_account` record, `AuthEvent.UserDeleted`, one `AuthEvent.DeviceDeleted` per device, auth record deleted, which cascades to the pending row); from 1 day before, if the 1-day reminder isn't sent yet, it sends `AuthEvent.AccountDeletionScheduled(reminder = true)` and records `reminder = ONE_DAY`; from 2 days before, if no reminder was sent, it sends the same event and records `TWO_DAYS`. A run that misses the 2-day window sends only the 1-day reminder. One failing account doesn't stop the others; the job reports the first failure afterwards. |
| `auth-handleRequestedDeletions` | 1 minute, successful runs not logged | `HandleRequestedAccountDeletions` | Schedules and cancels the deletions staff ask for with [`bookkme account erase` and `account keep`](../operator-guide.md#erase-an-account). Lists at most 100 accounts whose `authentication.deletion_request` isn't `NONE`, then per account, in its own transaction that locks the `authentication` row first: `SCHEDULE` stores the same `account_deletion` row as [Delete account](authorization/delete-account.md), due 7 days later, and sends `AuthEvent.AccountDeletionScheduled`, unless one is pending; `CANCEL` does the same as [Cancel account deletion](authorization/cancel-account-deletion.md); both then set `deletion_request` back to `NONE`. A `SCHEDULE` for an account on `deletion_hold` waits until the hold is lifted. One failing account doesn't stop the others; the job reports the first failure afterwards. |
| `auth-handleDormantAccounts` | 1 day | `HandleDormantAccounts` | Deletes accounts nobody used for 3 years, with warnings first. `authentication.last_active_at` is set by every token refresh and sign-in (`GenerateAuthToken` → `AccountDataSource.recordActivity`, at most once a day, and always when a warning is pending, which resets `dormancy_stage` to `ACTIVE`); existing accounts start at the 0.17.0 migration time. The job lists accounts whose last activity is older than 36 months minus 60 days and whose `authentication.deletion_hold` is false (`getDormantAccounts`); a held account gets no warning and is never deleted, and one put on hold after it was listed is skipped because the locked row no longer matches. For each, it first asks business which other members the businesses the user owns have (`BusinessClient.getOwnedBusinessMemberIds`, internal `GET /api/internal/owner/{userId}/members`) and skips the account while any of them was active within the 36 months, so an owner whose business is still in use is never warned or deleted. Then, in a transaction that locks the account first (`getDormantAccountForUpdate`) and skips it if it changed since it was listed: stage `ACTIVE` → sends `AuthEvent.AccountDormancyWarning(final = false, deletesAt = now + 60 days)` and stores `SENT_60_DAY_WARNING` with `dormancy_warned_at = now`; `SENT_60_DAY_WARNING` and 30 days before the deletion date (`first warning + 60 days`) → sends a second warning (`final = false`, same `deletesAt`) and stores `SENT_30_DAY_WARNING`; `SENT_30_DAY_WARNING` and 7 days before it → sends the final warning (`final = true`) and stores `SENT_7_DAY_WARNING`; each step keeps `dormancy_warned_at` at the first warning, so the deletion date never moves; `SENT_7_DAY_WARNING` and 60 days since the first warning → `AccountEraser.erase`, the same erasure as [Delete account](authorization/delete-account.md) (`authorization.erased_account` record, `AuthEvent.UserDeleted`, one `AuthEvent.DeviceDeleted(authId, deviceUuid)` per device, the account row deleted with its passkeys and devices). Warnings reach the user through [React to a dormancy warning](notifications/on-account-dormancy-warning.md). One failing account doesn't stop the others; the job reports the first failure afterwards. |
| `auth-reapplyErasures` | 1 minute, and at every start | `ReapplyAccountErasures` | Erases again the accounts a backup restore brought back, and the accounts staff erase with [`bookkme account erase --now`](../operator-guide.md#erase-at-once). Reads the `authorization.erased_account` rows with `reapply_requested` (set by that command and by the restore tool, see [Restoring prod](../../cli/deployment/ansible/README.md#restoring-prod)), then per row, in its own transaction, claims it first (`claimReapply`: an `UPDATE … SET reapply_requested = FALSE WHERE … AND reapply_requested`, which locks the row and lets only one instance through during a `start-first` deploy) and runs `AccountEraser.erase` when the account exists, or only sends `AuthEvent.UserDeleted` when it doesn't, so the other services still erase what they hold. It doesn't check `deletion_hold`; the command does. A normal start finds nothing to do. One failing account doesn't stop the others; the job reports the first failure afterwards. |
| `auth-deleteExpiredErasureRecords` | 1 day | `DeleteExpiredErasureRecords` | Deletes `authorization.erased_account` rows older than 60 days, twice the 30 days of backups, so every restore point still finds every erasure made after it. |
| `auth-deleteExpiredDemoAccounts` | 1 day | `DeleteExpiredDemoAccounts` | Erases [demo accounts](authorization/demo-start.md) whose demo ended more than 7 days ago (`authentication.demo_expires_at` before now − `DemoAccountPolicy.UPGRADE_GRACE_PERIOD`) and that were never [upgraded](authorization/demo-upgrade.md). It lists them (`getDemoAccountsExpiredBefore`), skips those with `deletion_hold`, and erases each in its own transaction that locks the account first (`getDemoAccountForUpdate`) and skips it if it was upgraded or put on hold since: `AccountEraser.erase`, the same erasure as [Delete account](authorization/delete-account.md) (`authorization.erased_account` record, so a restore runs it again, `AuthEvent.UserDeleted`, which deletes the demo's businesses and appointments in the other services, and one `AuthEvent.DeviceDeleted` per device). Each erasure adds 1 to `auth_demo_erased_total`. One failing account doesn't stop the others; the job reports the first failure afterwards. |
| `auth-deleteExpiredSentEmails` | 7 days, and at every start | `DeleteExpiredSentEmails` (`library/email`) | Deletes the copies the Hostinger Mail API saves in the sending mailbox's `INBOX.Sent` once they are 5 years old (calendar years, UTC), the retention the privacy policy states. Searches the folder oldest first (`before` two days past the cut-off, so the server's time zone can't hide one) and deletes, 100 at a time, the messages whose `date` is at least 5 years ago; it stops at the first younger one, a message without a date is kept, and one run deletes at most 500 pages (50,000 messages), well above a week of sending. Auth runs it because every deployment runs auth; a standalone notifications service sends from the same mailbox. With `development_token` it does nothing. |
| `auth-announceAccountRecovery` | 5 minutes, successful runs not logged | `AnnounceAccountRecovery` | Tells people whose recovery is open to update the app, once an operator asked for it (`bookkme prod recovery announce`, [Telling people about it](../email-verification.md#telling-people-about-it)). Reads at most 100 `authentication` rows with `recovery_notice = 'REQUESTED'` and a `recovery_allowed_until`; then, one transaction per account under its row lock, checks both again, sets `recovery_allowed_until` to now + 7 days and `recovery_notice` to `DONE`, and sends `AuthEvent.AccountRecoveryOpened` ([notice](notifications/on-account-recovery-opened.md)). One failing account doesn't stop the others and is retried on the next run. It normally finds nothing and calls no other service. |

**Consumed by:** `AuthEvent.DeviceDeleted` from inactive-device cleanup, dormant-account erasure and erasure replay → [notifications: remove the account/device association](notifications/on-device-deleted.md).

## Billing service

Registered in `registerBillingJobs` (`BillingMicroservice.kt`). The subscription check finds nothing to do until a store is connected and someone buys a subscription, and runs whether the flag `subscription_required` is on or off.

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `billing-checkOverdueSubscriptions` | 1 day, and at every start | `CheckOverdueSubscriptions` | Finds out what happened to subscriptions whose store sent no news: those not stored as `EXPIRED` whose `period_ends_at` passed within the last 30 days, the ones in a grace period included, and the `EXPIRED` ones marked `recoverable`, whose failed payment the store still retries, for 62 days: Apple retries for up to 60, and the last check must come after that. It also takes purchases Google Play still awaits an acknowledgement for (`awaits_acknowledgement`), and acknowledges them after the read; Google refunds them after three days without one. Each is read from its store outside any transaction and recorded like a notification (`RefreshSubscription`). That is one store call a day per such subscription, and normally none but the `recoverable` and the unacknowledged ones, since a renewal's notification moves `period_ends_at` ahead. Access lasts two days longer than the store's end date, so the store is asked before it ends even though two checks are a little more than a day apart. Nothing is written before a read succeeds: a subscription whose store can't be reached, or whose stored id can't be opened, is logged by its id, doesn't stop the others and is read again the next day. One the store no longer knows keeps its stored state, so its access ends at the date it already has. The job fails, and is logged as failed, when any read or acknowledgement did. |
| `billing-announceEndedEntitlements` | 1 day, and at every start | `AnnounceEndedEntitlements` | Sends `BillingEvent.EntitlementChanged` for entitlements that ran out by date alone, in batches of 100 owners. One `READ_COMMITTED` transaction reads the owners whose `announced_until` has passed and their subscriptions; a second one saves the new entitlements and sends the events. It saves only where `announced_until` has still passed, so an owner whose subscription changed in between keeps the newer entitlement and gets no event here. It doesn't wait for the check above: if the server was down for days, an ended entitlement can be announced first and the renewed one right after the check. |
| `billing-deleteExpiredTombstones` | 1 day | `DeleteExpiredTombstones` | `DeletedUserDataSource.deleteMarkedBefore` with `now - 60 days` in a `READ_COMMITTED` transaction: twice the 30-day backup window, and longer than a parked event lives. |

## Business service

Registered in `registerBusinessJobs` (`BusinessMicroservice.kt`).

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `business-rotateSigningKeys` | 7 days | `RotateSigningKeys` (`retireInterval = 7.days`) | Generates a new RSA key pair and inserts it as the active signing key, marks the previously active key `RETIRING`, then deletes any key that has been retired for more than `retireInterval`. |
| `business-deletePastScheduleDays` | 1 day | `DeletePastScheduleDays` | In one transaction, `BusinessDataSource.deletePastScheduleDays()` and `EmployeeDataSource.deletePastScheduleDays()` remove the day-off ranges whose end date and the extra working days whose date is before today in the business's time zone, for businesses and for their employees (employee days off are deleted since 0.24.0). |
| `business-expireEmployeeInvitations` | 1 day | `ExpireEmployeeInvitations` | `EmployeeInvitationDataSource.expireOldInvitations(now - 7.days)` — marks every still-`PENDING` invitation older than 7 days as `EXPIRED` and clears its `code_hash` column so the code can be reused. |
| `business-deleteProcessedEmployeeInvitations` | 1 day | `DeleteProcessedEmployeeInvitations` | `EmployeeInvitationDataSource.deleteProcessedInvitations(now - 30.days)` — hard-deletes every non-`PENDING` (redeemed, revoked, expired) invitation whose `updatedAt` is older than 30 days (or, for legacy rows with no `updatedAt`, whose `createdAt` is). The 30-day retention must stay longer than the 24-hour daily invitation quota window of [Invite employee](business/create-employee-invitation.md), since the quota counts these rows. |
| `business-deleteInactiveClients` | 1 day | `DeleteInactiveClients` | Reads every business's `business.client_data_retention_months` (`BusinessDataSource.getClientDataRetentionMonths`), then for each business, in its own `READ_COMMITTED` transaction (record locks only, so it doesn't hold up new clients of that business; `ClientRetentionMariaDbTest` shows REPEATABLE READ would), selects with `ClientDataSource.getInactiveClientIdsForUpdate(businessId, now - months)` the business's clients whose `last_activity_at` is older than the cutoff (`(business_id, last_activity_at)` index) and whose `deletion_hold` is false, locking them, and stops there when there are none. Otherwise it deletes them in one statement (`deleteClients`), records them in `business.erased_client` in one batch insert (`recordAll`), sends `BusinessEvent.ClientDeleted` for each, discards the business's data export (`DataExports.discard`) and shreds their keys last, which appointments erases exactly like a deletion from [Delete client](business/delete-client.md) ([React to client deletion](appointments/on-client-deleted.md)). `last_activity_at` is the client's latest booked visit end ([React to a booked client visit](business/on-client-visit-booked.md)), or when the row was created, edited or taken over by a booking; clients that existed before 0.17.0 start at the migration time. A client with an upcoming appointment is never deleted, since its activity is that appointment's end. A failing business doesn't stop the others; the job reports the first failure afterwards. |
| `business-reapplyErasures` | 1 minute, and at every start | `ReapplyClientErasures` | Deletes again the clients a backup restore brought back: per `business.erased_client` row with `reapply_requested`, in its own transaction, claims it first (`claimReapply`), deletes the client row if it exists (`ClientDataSource.deleteClient`), discards the business's data export (`DataExports.discard`, the row and its key), sends `BusinessEvent.ClientDeleted` and shreds the client's key last, the shred and the event either way (the restored key backup may predate the shred), which appointments erases like any client deletion ([React to client deletion](appointments/on-client-deleted.md)). One failing client doesn't stop the others. |
| `business-deleteExpiredErasureRecords` | 1 day | `DeleteExpiredErasureRecords` | Deletes `business.erased_client` rows older than 60 days. |
| `business-buildDataExports` | 1 minute | `BuildDataExports` (`library/export`, with `BusinessDataExportAssembler`) | Builds the queued business data exports the same way as `user-buildDataExports`, from the business's own data and appointments' part, and sends `BusinessEvent.ExportReady` in the transaction that stores the document. See [Start business data export](business/start-business-data-export.md). |
| `business-deleteExpiredDataExports` | 1 hour | `DeleteExpiredDataExports` (`library/export`) | Deletes `business.data_export` rows whose `expires_at` passed and shreds their documents' keys in the same transaction. |
| `business-deleteReleasedBusinessLinks` | 1 day | `DeleteReleasedBusinessLinks` | `BusinessLinkDataSource.deleteLinksReleasedBefore(now - 90.days)` and `deleteLinkChangesBefore(now - 90.days)` — deletes the `business.business_link` names a business replaced more than 90 days ago and the `business_link_change` records older than that. Until then a name resolves to its old business and nobody else can claim it, though setting a link and the lookup already treat an older release as free, so a late or failed run only leaves rows behind ([Set business link](business/set-business-link.md)). |
| `business-reportOnboardingStages` | 30 minutes, and at every start | `ReportOnboardingStages` | Counts, in one transaction that only reads, the businesses with `business.demo` false (`created`), with at least one service (`has_service`), whose work hours were saved (`schedule_set`, `work_hours_set`) and that hold a current link (`business_link.released_at` null, `has_link`), and sets the `onboarding_businesses{stage}` gauge. The appointments stages come from `appointments-reportOnboardingStages`; together they are the Onboarding panel of the Application dashboard. No event, no personal data. |

## User service

`Application.registerUserJobs` in `service/user/microservice/src/main/kotlin/com/bookk/user/microservice/UserMicroservice.kt`.

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `user-buildDataExports` | 1 minute | `BuildDataExports` (`library/export`, with `PersonalDataExportAssembler`) | Builds the queued personal data exports: fails abandoned builds that used up their 3 attempts, claims each queued row with a conditional `UPDATE` and a 10-minute lease (one instance per row), gathers the user's data from every service outside a transaction, then stores the gzipped document, encrypted under a new random key (`key_id`), under the claim and sends `UserEvent.DataExportReady` in the same transaction. A failed build goes back to the queue, and is `FAILED` after the third attempt. See [Start personal data export](user/start-personal-data-export.md) and [Data export](../data-export.md). |
| `user-deleteExpiredDataExports` | 1 hour | `DeleteExpiredDataExports` (`library/export`) | Deletes `user.data_export` rows whose `expires_at` passed (72 hours after the document was built or the export failed) and shreds their documents' keys in the same transaction. |
| `user-announceLegalDocuments` | 10 minutes, successful runs not logged | `AnnounceLegalDocuments` | Tells the accounts marked by `bookkme legal announce` about a new legal document version, at most 12 per run, so the emails stay within the mail provider's daily limit. For each it deletes the mark (`legal_document_notice`) and sends `UserEvent.LegalDocumentAnnounced` in one transaction; a mark another instance already deleted sends nothing. See [Legal documents](../legal-documents.md#announcing-a-version). |

### Appointment reminders

`appointments-sendReminders` runs every minute and sends three kinds of
reminder, only for `SCHEDULED` appointments. Each kind is its own phase in its
own `READ_COMMITTED` transaction, so a failing phase doesn't stop the others;
the job reports the first failure afterwards. Day summaries take one
transaction to find the businesses that are due and then one per batch of 100
of them, sorted by id, so a failing batch doesn't stop the others either.

- **Client reminders.** A business chooses up to two offsets out of 1 hour,
  2 hours, 24 hours and 48 hours (`appointment_settings.client_reminders`, a
  bit set, default 24 hours) in [Edit appointment settings](appointments/edit-appointment-settings.md).
  For each offset the job reads the appointments with a client account that
  start between `now + offset - 30 minutes` and `now + offset`, so a job that
  was down for up to half an hour catches up. They go to the client by push and Telegram, or by
  email when neither is enabled or reaches them, unless they turned
  `personal.reminders` off.
- **Employee reminders.** 15 minutes before every appointment, with a
  15-minute catch-up window. The job reads no employee setting: notifications
  drops the reminder unless the employee turned `business.reminders` on in
  [Update notification settings](notifications/update-notification-settings.md)
  (off by default). Push and Telegram first, email only without them.
- **Day summaries.** The number of the employee's appointments in that
  business tomorrow and the first start time, without client names, sent one
  hour after the business closes that day in its time zone: the end of the
  latest of the day's working hours (`working_hours`, or the hours of an extra
  working day, `appointment_extra_work_day`, on its date), at most 23:00, and
  23:00 when a range runs past midnight. On a day the business doesn't work (not a
  working day, a day off, or no hours) it goes at 19:00. "Tomorrow" is the
  business's local day. The job sends one to every employee with appointments
  tomorrow, once per business and day: in the same transaction it marks every
  due business done for tomorrow in `business_day_summary_done`, with or
  without appointments, and reads no schedule of a marked business again until
  that day starts in its time zone (`day_starts_at`). An appointment booked for
  tomorrow after that sends no late summary. Notifications drops it unless the
  employee turned
  `business.schedule` on (off by default). Push and Telegram first, email only
  without them.

A reminder whose time passed before the appointment was booked or last changed
(`updated_at`, else `created_at`) is skipped, so a booking made 30 minutes
ahead gets no 1-hour reminder, while its later offsets still fire. Suspended
employees (`appointment_permission_grants.suspended`) get no employee reminders
or summaries, and neither do appointments left without an employee by an erased
account (`employee_removed_at` set); their clients still get theirs.

Every reminder is claimed before its event is sent, with an `INSERT IGNORE` on
the claim table's primary key in the same transaction as the outbox write:
`appointment_reminder_sent (appointment_id, kind, starts_at)` and
`employee_day_summary_sent (employee_user_id, business_id, day)`. Concurrent
instances block on the key and insert nothing, so each reminder goes out once
per appointment, recipient and reminder time, across restarts and retries. The
claim includes the start time, so a rescheduled appointment gets reminders for
its new time. The reads skip claimed rows with `NOT EXISTS`, so claimed
reminders aren't reconsidered every minute. `appointments-deleteSentReminders`
deletes the claims a day later.

```mermaid
flowchart TD
    Start([Every minute]) --> Now[Capture now once]
    Now --> C[[READ_COMMITTED transaction]]
    C --> CKinds[For each client offset - getClientReminderCandidates kind, starts in now + offset - 30m .. now + offset]
    CKinds --> CDue{"booked or changed before from - offset?"}
    CDue -- No --> CSkip([Skip])
    CDue -- Yes --> CClaim{claimReminder appointmentId kind from - inserted?}
    CClaim -- No --> CSkip
    CClaim -- Yes --> CSend[eventProducer.send AppointmentEvent.Reminder clientUserId]
    CSend --> E[[READ_COMMITTED transaction]]
    CSkip --> E
    E --> EKinds["getEmployeeReminderCandidates starts in now .. now + 15m - not suspended"]
    EKinds --> EDue{due and claimReminder EMPLOYEE_BEFORE_APPOINTMENT?}
    EDue -- Yes --> ESend[eventProducer.send AppointmentEvent.EmployeeReminder employeeUserId]
    EDue -- No --> D
    ESend --> D[[READ_COMMITTED transaction]]
    D --> Schedules["getBusinessSchedules yesterday UTC, now - time zone, working days and hours, day offs ending and extra working days from yesterday, of businesses with no business_day_summary_done row whose day_starts_at is after now"]
    Schedules --> DDue{"summary time passed in the business's time zone? closing + 1h, at most 23 00, 19 00 without a shift"}
    DDue -- No --> Done([Done])
    DDue -- Yes --> Batch[["Due businesses sorted by id, 100 per READ_COMMITTED transaction"]]
    Batch --> Days["For each time zone in the batch - getEmployeeDays businessIds, tomorrow, tomorrow's local start .. day after's start, not summarized, not suspended"]
    Days --> DClaim{claimDaySummary employeeUserId businessId tomorrow - inserted?}
    DClaim -- Yes --> DSend[eventProducer.send AppointmentEvent.EmployeeDaySummary count firstStart]
    DClaim -- No --> Mark
    DSend --> Mark["markDaySummarized businessIds of the time zone, tomorrow, tomorrow's local start - INSERT IGNORE"]
    Mark --> Commit([Commit batch])
```

**Consumed by:** [React to a client appointment reminder](notifications/on-appointment-reminder.md),
[React to an employee appointment reminder](notifications/on-appointment-employee-reminder.md),
[React to an employee's day summary](notifications/on-appointment-employee-day-summary.md).

## Notifications service

Registered in `registerNotificationsJobs` (`NotificationsMicroservice.kt`).

| Job | Interval | Operation | What it does |
|---|---|---|---|
| `notifications-deleteExpiredTombstones` | 1 day | `DeleteExpiredTombstones` | `DeletedDeviceDataSource.deleteMarkedBefore` with `now - 60 days` in a `READ_COMMITTED` transaction. Longer than the 30 days a parked event lives, so a late replay still finds the deletion. |

## Adding a new job

1. Write the operation like any other (`domain/api` interface + `domain/impl` impl +
   `transactionManager.transaction { }`), registered in the service's `di/DI.kt`. Recurring jobs
   typically take no parameters and return `Result<Unit>`.
2. Register it in the service's `register<Svc>Jobs` with
   `scheduler.job("$<SVC>_SERVICE_NAME-<jobName>", interval) { scope.get<Op>().invoke().getOrThrow() }` — without
   `getOrThrow()` a failed `Result` is silently treated as success and never logged. If the
   service has no `register<Svc>Jobs` yet, add one, call it from `main()` inside
   `install(Scheduler) { }`, and add it to `registerMonolithJobs` in `MonolithServer.kt` — plus
   to the expected union and the prefix check in `MonolithJobsTest` (root project), which fail on
   a cross-service job-name clash, a service missing from the monolith, or a job name without its
   service prefix (the root project needs the service's `domain.api` as a `testImplementation`
   for the name constant).
3. Cover the wiring in the service's `<Svc>JobsTest` (microservice module, e.g. `BusinessJobsTest`):
   boot a scope of mocked operations with `startScopedApplication(<Svc>Scope) { scoped { op } }`
   (`testFixtures(projects.core.service)`), call `register<Svc>Jobs(SchedulerConfiguration())`, then
   use `testFixtures(projects.library.scheduler)`'s `registeredJobs()` (name → interval map, assert
   the whole map so a forgotten job fails) and `runJob(name)` (runs the action once, no timing).
   Per job: one test verifying the operation is invoked with the right arguments, one asserting a
   `Result.failure` propagates out of `runJob`. Timing/retry behavior itself is already covered by
   `library/scheduler`'s own `JobRunnerTest` — don't re-test it per service.
4. Add a row to this file's table for that service (create the service's section if it's the
   first scheduled job there).
