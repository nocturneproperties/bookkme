# Edit appointment settings

`PUT /api/appointments/settings/{businessId}` → `EditSettings`

Simple permission-gated update; the working schedule and day-offs live on
the business service and are not touched here (see the `Description` in the
route KDoc).

`automaticCompletion` controls whether the `MarkAppointmentsCompleted` job
completes scheduled appointments after their end day has passed in the
business's timezone (see [Appointment finalization](../scheduled-jobs.md#appointment-finalization)).
When off, staff record the outcome manually. Regardless of this setting,
a scheduled appointment left open becomes `UNRESOLVED` after its 7-day edit
window expires. Changing the setting does not reopen an unresolved appointment.
The field is optional on the request — a `null` keeps the stored value, so
clients that predate the field don't switch it back on.

`clientReminders` chooses when clients get a reminder before their appointment:
at most two different offsets out of 1 hour, 2 hours, 24 hours and 48 hours, or
an empty list for none. New and existing businesses start with 24 hours. A
`null` keeps the stored choice. It is checked before any transaction opens, and
the [`appointments-sendReminders` job](../scheduled-jobs.md#appointment-reminders)
reads it.

`onlineBookingPaused` stops clients from booking: while it is true, booking
requests and free slot lookups answer 422 `ONLINE_BOOKING_PAUSED` (see
[Create appointment request](create-appointment-request.md)). Staff keep
booking, editing and approving, pending requests stay pending, and reminders and
automatic completion run as usual. Pausing needs the same appointments update
grant as every other setting, and a `null` keeps the stored value.

`maxBookingDaysAhead` limits how many days after today, in the business time
zone, clients may book online: from 1 to 730, and 730 (two years) until the
business changes it. There is no unlimited value. Anything else answers 422 `MAX_BOOKING_DAYS_AHEAD_INVALID` before any
transaction opens, and a `null` keeps the stored value. Lowering it leaves
pending requests already sent for later dates as they are (see
[Create appointment request](create-appointment-request.md)).

`minBookingNoticeMinutes` is the notice a business needs before an online
booking starts: from 0 to 10080 minutes (7 days), and 0, no notice, until the
business changes it. Anything else answers 422 `MIN_BOOKING_NOTICE_INVALID`
before any transaction opens, and a `null` keeps the stored value. A notice
longer than `maxBookingDaysAhead` days would leave clients nothing to book, so
an update that ends up with one answers the same code, whichever of the two
fields it changes. That check reads the stored settings, which are locked first,
so two simultaneous updates can't each change one of the fields and pass.
Raising the notice leaves requests already sent as they are.

```mermaid
flowchart TD
    Start([PUT /api/appointments/settings/businessId]) --> PathCheck{path businessId == body.businessId?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Reminders{"clientReminders null, or at most 2 offsets without duplicates?"}
    Reminders -- No --> R422([422 CLIENT_REMINDERS_INVALID 300036])
    Reminders -- Yes --> Limit{"maxBookingDaysAhead null or 1..730?"}
    Limit -- No --> R422limit([422 MAX_BOOKING_DAYS_AHEAD_INVALID 300045])
    Limit -- Yes --> Notice{"minBookingNoticeMinutes null or 0..10080?"}
    Notice -- No --> R422notice([422 MIN_BOOKING_NOTICE_INVALID 300047])
    Notice -- Yes --> Tx[[Begin transaction]]
    Tx --> Lock[AppointmentSettingsDataSource.getForUpdate businessId]
    Lock --> Suspended{AppointmentPermissionDataSource.getPermission - grant row marked suspended?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller update permission?}
    Perm -- No --> R404([404 Error.OperationNotAllowed])
    Perm -- Yes --> Exists{settings found?}
    Exists -- No --> R404s([404 Error.NotFound])
    Exists -- Yes --> Fits{"resulting minBookingNoticeMinutes at most resulting maxBookingDaysAhead days?"}
    Fits -- No --> R422fits([422 MIN_BOOKING_NOTICE_INVALID 300047])
    Fits -- Yes --> Update[AppointmentSettingsDataSource.update update - automaticCompletion, clientReminders, onlineBookingPaused, maxBookingDaysAhead and minBookingNoticeMinutes only when non-null]
    Update --> Attach[Attach caller's permission onto the returned settings]
    Attach --> R200([200 Updated AppointmentSettings])
```
