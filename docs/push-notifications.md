# Push notifications

Pushes go out through Firebase Cloud Messaging. A visible push has a title and
a body, and a subject: a key and some data. The app uses the subject to find a
shown push again, for example to remove it once it is out of date, and to open
what the push is about when the user taps it. A data-only
push shows nothing and only tells the app something changed. The server and the
apps both follow this page, so a tag format, data key or `type` value changes
here first, together with the apps.

## Fields set for a push with a subject

| Field | Value |
|---|---|
| Android notification tag (`android.notification.tag`) | The subject key |
| APNs header `apns-collapse-id` | The subject key, at most 64 bytes |
| FCM data | The subject data |

On Android the app finds the shown notification by its tag. On iOS the
collapse id becomes the delivered notification's identifier. A second push with
the same key replaces the first on both. A push without a subject has none of
these fields.

## Subjects

Every shown push has a subject. Its data always has `type`, which says what
the push is about, plus the ids the app needs to open the matching screen when
the user taps it. Pushes about the same thing share a key, so a later one
replaces the earlier one: a cancellation replaces the approval of the same
appointment, and a deletion reminder or cancellation replaces the notice that
the account deletion was scheduled.

| Push | Sent to | Key | `type` | Other data |
|---|---|---|---|---|
| New appointment request | The assigned employee | `appointment_request:<requestId>` | `appointment.request_created` | `appointmentRequestId`, `businessId` |
| Request approved | The client | `appointment:<appointmentId>` | `appointment.request_approved` | `appointmentId`, `businessId` |
| Request edited by staff | The client | `appointment_request:<requestId>` | `appointment.request_updated` | `appointmentRequestId`, `businessId` |
| Request declined | The client | `appointment_request:<requestId>` | `appointment.request_rejected` | `appointmentRequestId`, `businessId` |
| Appointment cancelled | The client | `appointment:<appointmentId>` | `appointment.cancelled` | `appointmentId`, `businessId` |
| Appointment cancelled because the client deleted their account | The assigned employee | `appointment:<appointmentId>` | `appointment.cancelled_for_deleted_client` | `appointmentId`, `businessId` |
| Appointment given to another specialist | The client | `appointment:<appointmentId>` | `appointment.reassigned` | `appointmentId`, `businessId` |
| Appointment moved to another time or its services changed by the business | The client | `appointment:<appointmentId>` | `appointment.changed` | `appointmentId`, `businessId` |
| You were given an appointment | The new employee | `appointment:<appointmentId>` | `appointment.assigned` | `appointmentId`, `businessId` |
| Your appointment was given to another employee | The previous employee | `appointment:<appointmentId>` | `appointment.unassigned` | `appointmentId`, `businessId` |
| Your appointment is coming up | The client | `appointment:<appointmentId>` | `appointment.reminder` | `appointmentId`, `businessId` |
| Your next appointment starts soon | The assigned employee | `appointment:<appointmentId>` | `appointment.employee_reminder` | `appointmentId`, `businessId` |
| Your day tomorrow | The employee | `appointment_day:<businessId>:<date>` | `appointment.employee_day_summary` | `businessId`, `date` |
| Appointments and requests left without an employee because the employee deleted their account | The business owner and everyone allowed to update appointments | `employee:<employeeId>` | `appointment.left_without_employee` | `businessId`, `employeeId` |
| Employee joined through an invitation | Whoever sent the invitation | `employee:<employeeId>` | `employee.invitation_redeemed` | `businessId`, `employeeId` |
| An employee asked to delete their account and leaves the business on the deletion date | The business owner and everyone allowed to update appointments, the employee excepted | `employee:<employeeId>` | `employee.leaving` | `businessId`, `employeeId` |
| The employee cancelled the deletion and stays | The same people | `employee:<employeeId>` | `employee.staying` | `businessId`, `employeeId` |
| Business data export ready | The business owner | `business_data_export:<businessId>` | `account.business_data_export_ready` | `businessId` |
| Personal data export ready | The account holder | `data_export` | `account.data_export_ready` | none |
| Account deletion scheduled | The account holder | `account_deletion` | `account.deletion_scheduled` | none |
| Account deletion reminder | The account holder | `account_deletion` | `account.deletion_reminder` | none |
| Account deletion cancelled | The account holder | `account_deletion` | `account.deletion_cancelled` | none |
| Account recovery open, app update needed | The account holder | `account_recovery` | `account.recovery_opened` | none |
| Account access restored | The account holder | `account_recovery` | `account.access_restored` | none |
| Dormancy warning | The account holder | `account_dormancy` | `account.dormancy_warning` | none |
| Final dormancy warning | The account holder | `account_dormancy` | `account.dormancy_final_warning` | none |

Ids are in their standard 36-character form, the same ids the routes return:
`appointmentId` for `GET /api/appointments/{id}`, `appointmentRequestId` for
the request routes, `businessId` and `employeeId` for
`GET /api/business/{businessId}/employee/{id}`. On an appointment or request
push, `businessId` is the business it belongs to, so a user working for several
businesses opens it in the right one; `date` on a day summary is the
business-local day it lists (`YYYY-MM-DD`), so the app opens that day of the
employee's schedule in that business. The thing a push points to
may be gone by the time the user taps it (an appointment of a client the
business removed, an employee removed again), so the app handles a 404 there.

An event published by an older server has no id for its push, which then goes
out without a subject: the new-request push from a server older than 0.21.0,
and the approved, declined, cancelled and employee-joined pushes from a server
older than 0.22.0. A new-request push from a 0.21.0 server has its
`appointmentRequestId` but no `businessId`.

A `type` is the push's message key in the server's translation files, the same
name its title and body come from, so renaming a message key changes the
`type` and needs the apps changed too. The app tells a shown push from a
data-only one by its `notification` part, not by `type`: the data-only `type`
values below never appear on a shown push.

## Data-only pushes

A data-only push has no title or body and is never shown. It goes to every
device of the user that has a push token, and never by email or Telegram. It
follows the same notification settings as the shown push it belongs to: it is
not sent when the user turned off push notifications or that kind of
notification (`business.appointments` for `appointment.request_resolved`),
since no shown push was sent either.

| Field | Value |
|---|---|
| `notification` | Not set |
| FCM data `type` | What happened, from the table below |
| Android priority (`android.priority`) | `normal` |
| APNs `aps` | `content-available` = 1, no `alert`, `sound` or `badge` |
| APNs headers | `apns-push-type: background`, `apns-priority: 5` |

| `type` | Sent to | Other data | When |
|---|---|---|---|
| `appointment.request_resolved` | The request's assigned employee | `appointmentRequestId` = `<requestId>` | The request stopped being pending: approved, declined, withdrawn by the client, cancelled once its slot passed, or deleted with its client or the client's account. Not sent when the deleted account is the employee's own |

On receiving it, the app removes the shown push whose Android tag or APNs
collapse id is `appointment_request:<requestId>`. Delivery is not guaranteed:
Android may delay a normal-priority message, and iOS may delay or drop a
background push. The app ignores a `type` it does not know.
