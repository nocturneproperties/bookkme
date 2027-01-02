# Operation activity diagrams

One Mermaid activity diagram per HTTP route that mutates state (every
`POST`/`PUT`/`PATCH`/`DELETE` route backed by a business operation), plus
one per asynchronous reaction to a cross-service Kafka event, grouped by
microservice. Each route's KDoc carries a `See:` line pointing at its file,
so the diagram is reachable both from here and from the route handler in
the code. Every diagram whose operation sends a cross-service event ends
with a **Consumed by** line linking forward to the diagram(s) that react to
it; every reaction diagram links back to the producer(s) that fire it, so
following either direction from any file traces the whole cascade.

Read-only (`GET`) routes and routes with no persisted side effect (e.g.
issuing a signed quote token) are out of scope — see [Database ER
diagrams](../database/README.md) for the schema those mutations write
to. Background operations that run on a timer instead of a route or event
are documented separately in [Scheduled (recurring)
jobs](scheduled-jobs.md).

- [Appointments service](#appointments-service)
- [Authorization service](#authorization-service)
- [Business service](#business-service)
- [Debug service (dev only)](#debug-service-dev-only)
- [Notifications service](#notifications-service)
- [User service](#user-service)
- [Cross-service event map](#cross-service-event-map)
- [Scheduled (recurring) jobs](scheduled-jobs.md)

## Appointments service

The scheduled [appointment finalization](scheduled-jobs.md#appointment-finalization)
flow covers end-of-day completion and unresolved outcomes after the edit window,
and [appointment reminders](scheduled-jobs.md#appointment-reminders) covers the
reminders sent to clients and employees.

| Route | Diagram |
|---|---|
| `POST /api/appointments/enabled/{businessId}` | [Enable appointments for business](appointments/enable-appointments-for-business.md) |
| `POST /api/appointments/request` | [Create appointment request](appointments/create-appointment-request.md) |
| `PUT /api/appointments/request/{id}` | [Edit appointment request](appointments/update-appointment-request.md) |
| `POST /api/appointments/reassign/{businessId}` | [Move an employee's bookings](appointments/reassign-employee-bookings.md) |
| `POST /api/appointments/request/{id}/decline` | [Decline appointment request](appointments/decline-appointment-request.md) |
| `POST /api/appointments/request/{id}/withdraw` | [Withdraw appointment request](appointments/withdraw-appointment-request.md) |
| `PUT /api/appointments/{id}` | [Update appointment (reschedule)](appointments/update-appointment.md) |
| `POST /api/appointments` | [Create appointment from a pending request](appointments/create-appointment-from-request.md) |
| `POST /api/appointments/instant` | [Create instant appointment](appointments/create-appointment-instant.md) |
| `POST /api/appointments/{id}/cancel` | [Cancel appointment](appointments/cancel-appointment.md) |
| `POST /api/appointments/{id}/no-show` | [Mark appointment as no-show](appointments/mark-appointment-no-show.md) |
| `POST /api/appointments/{id}/complete` | [Complete appointment](appointments/complete-appointment.md) |
| `PUT /api/appointments/settings/{businessId}` | [Edit appointment settings](appointments/edit-appointment-settings.md) |
| `POST /api/appointments/businesses/{businessId}` | [Save business](appointments/save-business.md) |
| `DELETE /api/appointments/businesses/{businessId}` | [Remove saved business](appointments/remove-saved-business.md) |

Reactions to cross-service events:

| Event | Diagram |
|---|---|
| `BusinessEvent.Deleted` | [React to business deletion](appointments/on-business-deleted.md) |
| `BusinessEvent.Updated` | [React to business update](appointments/on-business-updated.md) |
| `AuthEvent.UserDeleted` | [React to user deletion](appointments/on-user-deleted.md) |
| `BusinessEvent.EmployeePermissionsChanged` | [React to an employee permissions change](appointments/on-employee-permissions-changed.md) |
| `BusinessEvent.ClientLinked` | [React to a client getting an account](appointments/on-client-linked.md) |
| `BusinessEvent.ClientUpdated` | [React to client details change](appointments/on-client-updated.md) |
| `BusinessEvent.ClientDeleted` | [React to client deletion](appointments/on-client-deleted.md) |
| `BusinessEvent.DemoBusinessSeeded` | [React to a seeded demo business](appointments/on-demo-business-seeded.md) |
| `AuthEvent.DemoUpgraded` | [React to a demo upgrade](appointments/on-demo-upgraded.md) |

## Authorization service

| Route | Diagram |
|---|---|
| `POST /api/auth/passkey/sign_up/challenge` | [Get sign-up challenge](authorization/sign-up-challenge.md) |
| `POST /api/auth/sign_up` | [Verify sign-up (create account)](authorization/sign-up.md) |
| `POST /api/auth/email` | [Request an email change code](authorization/start-email-change.md) |
| `POST /api/auth/email/confirm` | [Confirm an email change](authorization/confirm-email-change.md) |
| `POST /api/auth/recovery/start` | [Request an account recovery code](authorization/start-account-recovery.md) |
| `POST /api/auth/recovery/challenge` | [Get the passkey challenge of a recovery](authorization/get-account-recovery-challenge.md) |
| `POST /api/auth/recovery/finish` | [Finish an account recovery](authorization/finish-account-recovery.md) |
| `POST /api/auth/sign_in` | [Verify sign-in](authorization/sign-in.md) |
| `POST /api/auth/telegram/sign_in` | [Sign in with Telegram](authorization/telegram-sign-in.md) |
| `POST /api/auth/demo` | [Start a demo account](authorization/demo-start.md) |
| `POST /api/auth/demo/upgrade/challenge` | [Upgrade a demo account (start)](authorization/demo-upgrade.md) |
| `POST /api/auth/demo/upgrade` | [Upgrade a demo account (finish)](authorization/demo-upgrade.md) |
| `POST /api/auth/refresh` | [Refresh access token](authorization/refresh-token.md) |
| `DELETE /api/auth/session` | [Sign out](authorization/sign-out.md) |
| `GET /api/auth/cache_key` | [Get the cache key](authorization/cache-key.md) |
| `DELETE /api/auth/account` | [Delete account](authorization/delete-account.md) |
| `DELETE /api/auth/account/deletion` | [Cancel account deletion](authorization/cancel-account-deletion.md) |
| `POST /api/auth/passkey/confirm_action` | [Confirm a sensitive action with a passkey](authorization/action-confirmation.md) |
| `POST /api/auth/passkey/add/finish` | [Add passkey to account](authorization/add-passkey.md) |
| `DELETE /api/auth/passkey/{id}` | [Delete passkey](authorization/delete-passkey.md) |

Reactions to cross-service events:

| Event | Diagram |
|---|---|
| `NotificationsEvent.DeviceReplaced` | [React to a replaced device](authorization/on-device-replaced.md) |

## Business service

| Route | Diagram |
|---|---|
| `POST /api/business` | [Create business](business/create-business.md) |
| `POST /api/business/{businessId}/export` | [Start business data export](business/start-business-data-export.md) |
| `PUT /api/business/{id}` | [Update business](business/update-business.md) |
| `PUT /api/business/{id}/dashboard` | [Set dashboard business](business/set-dashboard-business.md) |
| `PUT /api/business/{id}/link` | [Set business link](business/set-business-link.md) |
| `PUT /api/business/{id}/logo` | [Set business logo](business/set-business-logo.md) |
| `DELETE /api/business/{id}/logo` | [Remove business logo](business/delete-business-logo.md) |
| `POST /api/business/{businessId}/clients` | [Create client](business/create-client.md) |
| `POST /api/business/{businessId}/clients/import` | [Import clients](business/import-clients.md) |
| `DELETE /api/business/{businessId}/clients/{id}` | [Delete client](business/delete-client.md) |
| `PUT /api/business/{businessId}/clients/{id}` | [Update client](business/update-client.md) |
| `PUT /api/business/{businessId}/employee/{id}` | [Update employee](business/update-employee.md) |
| `PUT /api/business/{businessId}/employee/{id}/permissions` | [Set employee permissions](business/set-employee-permissions.md) |
| `PUT /api/business/{businessId}/employee/{id}/suspension` | [Set employee suspension](business/set-employee-suspension.md) |
| `POST /api/business/{businessId}/employee_invitation` | [Invite employee](business/create-employee-invitation.md) |
| `POST /api/business/employee_invitation/redeem` | [Join business](business/join-business.md) |
| `POST /api/business/{businessId}/employee_invitation/{id}/revoke` | [Revoke employee invitation](business/revoke-employee-invitation.md) |
| `POST /api/business/{businessId}/service` | [Create service](business/create-service.md) |
| `PUT /api/business/{businessId}/service/{id}` | [Update service](business/update-service.md) |
| `DELETE /api/business/{businessId}/service/{id}` | [Delete service](business/delete-service.md) |
| `POST /api/business/{businessId}/service_group` | [Create service group](business/create-service-group.md) |
| `PUT /api/business/{businessId}/service_group/{id}` | [Rename service group](business/update-service-group.md) |
| `DELETE /api/business/{businessId}/service_group/{id}` | [Delete service group](business/delete-service-group.md) |
| `POST /api/internal/business/{id}/appointment-booking-context` | [Get appointment booking context (internal)](business/get-appointment-booking-context.md) |
| `POST /api/internal/business/{id}/staff-booking-context` | [Get staff booking context (internal)](business/get-staff-booking-context.md) |

Reactions to cross-service events:

| Event | Diagram |
|---|---|
| `AuthEvent.UserDeleted` | [React to user deletion](business/on-user-deleted.md) |
| `AuthEvent.AccountDeletionScheduled` | [React to a scheduled account deletion](business/on-account-deletion-scheduled.md) |
| `AuthEvent.AccountDeletionCancelled` | [React to a cancelled account deletion](business/on-account-deletion-cancelled.md) |
| `AuthEvent.DemoAccountCreated` | [React to a new demo account](business/on-demo-account-created.md) |
| `AuthEvent.DemoUpgraded` | [React to a demo upgrade](business/on-demo-upgraded.md) |
| `UserEvent.Updated` | [React to user profile update](business/on-user-updated.md) |
| `AppointmentEvent.ClientVisitBooked` | [React to a booked client visit](business/on-client-visit-booked.md) |

## Debug service (dev only)

| Route | Diagram |
|---|---|
| `POST /api/debug/sign_in` | [Sign in without a passkey](debug/sign-in.md) |

## Notifications service

| Route | Diagram |
|---|---|
| `PUT /api/notification/settings` | [Update notification settings](notifications/update-notification-settings.md) |
| `PUT /api/notifications/{deviceUuid}/token` | [Update push notification token](notifications/update-push-token.md) |
| `DELETE /api/notifications/{deviceUuid}/token` | [Remove push notification token](notifications/delete-push-token.md) |

Reactions to cross-service events (all handled by the same
`NotificationEventHandler`):

| Event | Diagram |
|---|---|
| `AuthEvent.DeviceCreated` | [React to device creation](notifications/on-device-created.md) |
| `AuthEvent.UserDeleted` | [React to user deletion](notifications/on-user-deleted.md) |
| `AuthEvent.DeviceLanguageUpdated` | [React to device language change](notifications/on-device-language-updated.md) |
| `AuthEvent.AccountDormancyWarning` | [React to a dormancy warning](notifications/on-account-dormancy-warning.md) |
| `AuthEvent.AccountDeletionScheduled` | [React to a scheduled account deletion](notifications/on-account-deletion-scheduled.md) |
| `AuthEvent.AccountDeletionCancelled` | [React to a cancelled account deletion](notifications/on-account-deletion-cancelled.md) |
| `AuthEvent.AccountRecovered` | [React to a recovered account](notifications/on-account-recovered.md) |
| `AuthEvent.AccountRecoveryOpened` | [React to an announced account recovery](notifications/on-account-recovery-opened.md) |
| `UserEvent.DataExportReady` | [React to a ready personal data export](notifications/on-data-export-ready.md) |
| `UserEvent.LegalDocumentAnnounced` | [React to an announced legal document](notifications/on-legal-document-announced.md) |
| `BusinessEvent.ExportReady` | [React to a ready business data export](notifications/on-business-export-ready.md) |
| `AuthEvent.DeviceDeleted` | [React to device deletion](notifications/on-device-deleted.md) |
| `AuthEvent.DeviceSignedOut` | [React to device sign-out](notifications/on-device-signed-out.md) |
| `AuthEvent.TelegramActionConfirmed` | [React to a Telegram action confirmation](notifications/on-telegram-action-confirmed.md) |
| `UserEvent.Updated` | [React to user profile update](notifications/on-user-updated.md) |
| `AppointmentEvent.RequestCreated` | [React to appointment request creation](notifications/on-appointment-request-created.md) |
| `AppointmentEvent.RequestApproved` | [React to appointment request approval](notifications/on-appointment-request-approved.md) |
| `AppointmentEvent.RequestRejected` | [React to appointment request decline](notifications/on-appointment-request-rejected.md) |
| `AppointmentEvent.RequestResolved` | [React to a resolved appointment request](notifications/on-appointment-request-resolved.md) |
| `AppointmentEvent.RequestUpdated` | [React to an edited appointment request](notifications/on-appointment-request-updated.md) |
| `AppointmentEvent.Cancelled` | [React to appointment cancellation](notifications/on-appointment-cancelled.md) |
| `AppointmentEvent.CancelledForDeletedClient` | [React to an appointment cancelled by a client's account deletion](notifications/on-appointment-cancelled-for-deleted-client.md) |
| `AppointmentEvent.LeftWithoutEmployee` | [React to appointments left without an employee](notifications/on-appointment-left-without-employee.md) |
| `AppointmentEvent.Reassigned` | [React to an appointment given to another employee](notifications/on-appointment-reassigned.md) |
| `AppointmentEvent.Changed` | [React to an appointment the business changed](notifications/on-appointment-changed.md) |
| `AppointmentEvent.Reminder` | [React to a client appointment reminder](notifications/on-appointment-reminder.md) |
| `AppointmentEvent.EmployeeReminder` | [React to an employee appointment reminder](notifications/on-appointment-employee-reminder.md) |
| `AppointmentEvent.EmployeeDaySummary` | [React to an employee's day summary](notifications/on-appointment-employee-day-summary.md) |
| `BusinessEvent.EmployeeInvitationRedeemed` | [React to an employee joining the business](notifications/on-employee-invitation-redeemed.md) |
| `BusinessEvent.EmployeeLeaving` | [React to an employee leaving](notifications/on-employee-leaving.md) |
| `BusinessEvent.EmployeeStaying` | [React to an employee staying](notifications/on-employee-staying.md) |

## Billing service

| Route | Diagram |
|---|---|
| `POST /api/billing/app-store/purchases` | [Record an App Store purchase](billing/record-app-store-purchase.md) |
| `POST /api/billing/google-play/purchases` | [Record a Google Play purchase](billing/record-google-play-purchase.md) |
| `POST /api/billing/app-store/notifications` | [Handle an App Store notification](billing/handle-app-store-notification.md) |
| `POST /api/billing/google-play/notifications` | [Handle a Google Play notification](billing/handle-google-play-notification.md) |

Reactions to cross-service events:

| Event | Diagram |
|---|---|
| `AuthEvent.UserDeleted` | [React to user deletion](billing/on-user-deleted.md) |

## User service

| Route | Diagram |
|---|---|
| `PATCH /api/user/me` | [Update user](user/update-user.md) |
| `POST /api/user/me/legal` | [Accept legal documents](user/accept-legal-documents.md) |
| `POST /api/user/export` | [Start personal data export](user/start-personal-data-export.md) |
| `POST /api/internal/user` | [Create user (internal)](user/create-user-internal.md) |
| `POST /api/internal/user/{id}/email` | [Store a verified email (internal)](user/change-user-email-internal.md) |
| `POST /api/internal/user/{id}/telegram_username` | [Store the Telegram username (internal)](user/change-telegram-username-internal.md) |
| `POST /api/internal/user/{id}/demo_upgrade` | [Replace a demo profile (internal)](user/upgrade-demo-profile-internal.md) |

Reactions to cross-service events:

| Event | Diagram |
|---|---|
| `AuthEvent.UserDeleted` | [React to user deletion](user/on-user-deleted.md) |

## Cross-service event map

Every event that crosses a service boundary, who fires it, and who reacts.
`AuthEvent.UserDeleted` is the widest fan-out in the system — five services
react to a single account deletion, independently and in no guaranteed
order.

Every event is delivered through the transactional outbox: the
`eventProducer.send` node in each producer diagram stores the event in the
service's `outbox_event` table inside the operation's transaction, and
`OutboxRelay` publishes it after commit. An event therefore exists only if
the operation committed, and reaches its consumers at least once. See
[Transactional outbox](../transactional-outbox.md) for the full flow.

| Event | Producer | Consumer(s) |
|---|---|---|
| `AuthEvent.UserDeleted` | [`auth-handleScheduledDeletions` job](scheduled-jobs.md) (requested by [Delete account](authorization/delete-account.md)), [sign-up compensation](authorization/sign-up.md), [Telegram sign-up compensation](authorization/telegram-sign-in.md), [`auth-handleDormantAccounts` job](scheduled-jobs.md), [`auth-reapplyErasures` job](scheduled-jobs.md) | [appointments](appointments/on-user-deleted.md), [business](business/on-user-deleted.md), [notifications](notifications/on-user-deleted.md), [billing](billing/on-user-deleted.md), [user](user/on-user-deleted.md) |
| `AuthEvent.DeviceDeleted` | [`auth-deleteInactiveDevices`, `auth-handleScheduledDeletions`, `auth-handleDormantAccounts` and `auth-reapplyErasures` jobs](scheduled-jobs.md), [React to a replaced device](authorization/on-device-replaced.md) | [notifications](notifications/on-device-deleted.md) |
| `NotificationsEvent.DeviceReplaced` | [Update push notification token](notifications/update-push-token.md) | [authorization](authorization/on-device-replaced.md) |
| `AuthEvent.DemoAccountCreated` | [Start a demo account](authorization/demo-start.md) | [business](business/on-demo-account-created.md) |
| `BusinessEvent.DemoBusinessSeeded` | [React to a new demo account](business/on-demo-account-created.md) | [appointments](appointments/on-demo-business-seeded.md) |
| `AuthEvent.DemoUpgraded` | [Upgrade a demo account](authorization/demo-upgrade.md) | [business](business/on-demo-upgraded.md), [appointments](appointments/on-demo-upgraded.md) |
| `AuthEvent.DeviceCreated` | [Verify sign-up](authorization/sign-up.md), [Verify sign-in](authorization/sign-in.md), [Sign in with Telegram](authorization/telegram-sign-in.md), [Start a demo account](authorization/demo-start.md), [Finish an account recovery](authorization/finish-account-recovery.md) | [notifications](notifications/on-device-created.md) |
| `AuthEvent.DeviceLanguageUpdated` | [Verify sign-in](authorization/sign-in.md), [Sign in with Telegram](authorization/telegram-sign-in.md), [Finish an account recovery](authorization/finish-account-recovery.md) | [notifications](notifications/on-device-language-updated.md) |
| `AuthEvent.DeviceSignedOut` | [Sign out](authorization/sign-out.md), [Refresh access token](authorization/refresh-token.md) (reused refresh token) | [notifications](notifications/on-device-signed-out.md) |
| `AuthEvent.AccountRecovered` | [Finish an account recovery](authorization/finish-account-recovery.md) | [notifications](notifications/on-account-recovered.md) |
| `AuthEvent.AccountRecoveryOpened` | [`auth-announceAccountRecovery` job](scheduled-jobs.md) | [notifications](notifications/on-account-recovery-opened.md) |
| `AuthEvent.AccountDormancyWarning` | [`auth-handleDormantAccounts` job](scheduled-jobs.md) | [notifications](notifications/on-account-dormancy-warning.md) |
| `AuthEvent.AccountDeletionScheduled` | [Delete account](authorization/delete-account.md), [`auth-handleRequestedDeletions` job](scheduled-jobs.md) (requested by staff), [`auth-handleScheduledDeletions` job](scheduled-jobs.md) (reminders) | [business](business/on-account-deletion-scheduled.md), [notifications](notifications/on-account-deletion-scheduled.md) |
| `AuthEvent.AccountDeletionCancelled` | [Cancel account deletion](authorization/cancel-account-deletion.md), [`auth-handleRequestedDeletions` job](scheduled-jobs.md) (requested by staff) | [business](business/on-account-deletion-cancelled.md), [notifications](notifications/on-account-deletion-cancelled.md) |
| `AuthEvent.TelegramActionConfirmed` | [Confirm an action through Telegram](authorization/telegram-confirm-action.md) | [notifications](notifications/on-telegram-action-confirmed.md) |
| `BusinessEvent.Updated` | [Update business](business/update-business.md) | [appointments](appointments/on-business-updated.md) |
| `BusinessEvent.Deleted` | [React to user deletion (business)](business/on-user-deleted.md) | [appointments](appointments/on-business-deleted.md) |
| `BusinessEvent.EmployeeInvitationRedeemed` | [Join business](business/join-business.md) | [notifications](notifications/on-employee-invitation-redeemed.md) |
| `BusinessEvent.EmployeeLeaving` | [React to a scheduled account deletion (business)](business/on-account-deletion-scheduled.md) | [notifications](notifications/on-employee-leaving.md) |
| `BusinessEvent.EmployeeStaying` | [React to a cancelled account deletion (business)](business/on-account-deletion-cancelled.md) | [notifications](notifications/on-employee-staying.md) |
| `BusinessEvent.EmployeePermissionsChanged` | [Join business](business/join-business.md), [Set employee permissions](business/set-employee-permissions.md), [Set employee suspension](business/set-employee-suspension.md) | [appointments](appointments/on-employee-permissions-changed.md) |
| `BusinessEvent.ClientLinked` | [Get appointment booking context (internal)](business/get-appointment-booking-context.md), [React to user profile update (business)](business/on-user-updated.md) | [appointments](appointments/on-client-linked.md) |
| `BusinessEvent.ClientUpdated` | [Update client](business/update-client.md), [React to user profile update (business)](business/on-user-updated.md) | [appointments](appointments/on-client-updated.md) |
| `BusinessEvent.ClientDeleted` | [Delete client](business/delete-client.md), [`business-deleteInactiveClients` job](scheduled-jobs.md), [`business-reapplyErasures` job](scheduled-jobs.md) | [appointments](appointments/on-client-deleted.md) |
| `AppointmentEvent.ClientVisitBooked` | [Create appointment request](appointments/create-appointment-request.md), [Create appointment from a pending request](appointments/create-appointment-from-request.md), [Create instant appointment](appointments/create-appointment-instant.md), [Update appointment (reschedule)](appointments/update-appointment.md), [Edit appointment request](appointments/update-appointment-request.md), [React to a seeded demo business](appointments/on-demo-business-seeded.md) | [business](business/on-client-visit-booked.md) |
| `UserEvent.Updated` | [Create user (internal)](user/create-user-internal.md), [Update user](user/update-user.md), [Confirm an email change](authorization/confirm-email-change.md) through [Store a verified email](user/change-user-email-internal.md), [Sign in with Telegram](authorization/telegram-sign-in.md) through [Store the Telegram username](user/change-telegram-username-internal.md), [Upgrade a demo account](authorization/demo-upgrade.md) through [Replace a demo profile](user/upgrade-demo-profile-internal.md) | [business](business/on-user-updated.md), [notifications](notifications/on-user-updated.md) |
| `BusinessEvent.ExportReady` | [Start business data export](business/start-business-data-export.md) (`business-buildDataExports` job) | [notifications](notifications/on-business-export-ready.md) |
| `UserEvent.DataExportReady` | [Start personal data export](user/start-personal-data-export.md) (`user-buildDataExports` job) | [notifications](notifications/on-data-export-ready.md) |
| `UserEvent.LegalDocumentAnnounced` | [`user-announceLegalDocuments` job](scheduled-jobs.md) | [notifications](notifications/on-legal-document-announced.md) |
| `AppointmentEvent.RequestCreated` | [Create appointment request](appointments/create-appointment-request.md), [Edit appointment request](appointments/update-appointment-request.md), [Move an employee's bookings](appointments/reassign-employee-bookings.md) | [notifications](notifications/on-appointment-request-created.md) |
| `AppointmentEvent.RequestApproved` | [Create appointment from a pending request](appointments/create-appointment-from-request.md), [Create appointment request](appointments/create-appointment-request.md) (auto-approval) | [notifications](notifications/on-appointment-request-approved.md) |
| `AppointmentEvent.RequestRejected` | [Decline appointment request](appointments/decline-appointment-request.md) | [notifications](notifications/on-appointment-request-rejected.md) |
| `AppointmentEvent.RequestUpdated` | [Edit appointment request](appointments/update-appointment-request.md), [Move an employee's bookings](appointments/reassign-employee-bookings.md) | [notifications](notifications/on-appointment-request-updated.md) |
| `AppointmentEvent.RequestResolved` | [Create appointment from a pending request](appointments/create-appointment-from-request.md), [Decline appointment request](appointments/decline-appointment-request.md), [Withdraw appointment request](appointments/withdraw-appointment-request.md), [Edit appointment request](appointments/update-appointment-request.md), [Move an employee's bookings](appointments/reassign-employee-bookings.md), [`appointments-deleteOutdatedRequests` job](scheduled-jobs.md), [React to client deletion (appointments)](appointments/on-client-deleted.md), [React to user deletion (appointments)](appointments/on-user-deleted.md) | [notifications](notifications/on-appointment-request-resolved.md) |
| `AppointmentEvent.Cancelled` | [Cancel appointment](appointments/cancel-appointment.md), [React to client deletion (appointments)](appointments/on-client-deleted.md), [React to user deletion (appointments)](appointments/on-user-deleted.md) | [notifications](notifications/on-appointment-cancelled.md) |
| `AppointmentEvent.CancelledForDeletedClient` | [React to user deletion (appointments)](appointments/on-user-deleted.md), [React to a client getting an account (appointments)](appointments/on-client-linked.md) | [notifications](notifications/on-appointment-cancelled-for-deleted-client.md) |
| `AppointmentEvent.LeftWithoutEmployee` | [React to user deletion (appointments)](appointments/on-user-deleted.md) | [notifications](notifications/on-appointment-left-without-employee.md) |
| `AppointmentEvent.Reassigned` | [Update appointment](appointments/update-appointment.md), [Move an employee's bookings](appointments/reassign-employee-bookings.md) | [notifications](notifications/on-appointment-reassigned.md) |
| `AppointmentEvent.Changed` | [Update appointment](appointments/update-appointment.md) | [notifications](notifications/on-appointment-changed.md) |

Device identity is `(authId, deviceUuid)` in authorization and notifications. `DeviceDeleted` and `DeviceLanguageUpdated` carry the account; legacy events without it stay parked for manual reconciliation.
| `AppointmentEvent.Reminder` | [`appointments-sendReminders` job](scheduled-jobs.md#appointment-reminders) | [notifications](notifications/on-appointment-reminder.md) |
| `AppointmentEvent.EmployeeReminder` | [`appointments-sendReminders` job](scheduled-jobs.md#appointment-reminders) | [notifications](notifications/on-appointment-employee-reminder.md) |
| `AppointmentEvent.EmployeeDaySummary` | [`appointments-sendReminders` job](scheduled-jobs.md#appointment-reminders) | [notifications](notifications/on-appointment-employee-day-summary.md) |
| `BillingEvent.EntitlementChanged` | [`billing-announceEndedEntitlements` and `billing-checkOverdueSubscriptions` jobs](scheduled-jobs.md#billing-service), [Record an App Store purchase](billing/record-app-store-purchase.md), [Record a Google Play purchase](billing/record-google-play-purchase.md), [Handle an App Store notification](billing/handle-app-store-notification.md), [Handle a Google Play notification](billing/handle-google-play-notification.md) | none yet |
