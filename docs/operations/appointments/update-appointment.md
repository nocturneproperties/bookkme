# Update appointment (reschedule)

`PUT /api/appointments/{id}` → `UpdateAppointment`

Edits a `SCHEDULED`, `COMPLETED` or `NO_SHOW` appointment within its 7-day
edit window — date, note, assigned employee and services. `CANCELLED` is
terminal; staff must create a new appointment rather than restore it.
`UNRESOLVED` is immutable and returns `APPOINTMENT_EDIT_WINDOW_CLOSED` (300026).
The body (`AppointmentUpdate`) carries only ids: `employeeId` and
`services` as `RequestedService(serviceId, count)`. No name, contact or price
is ever taken from the client:

- the **client** and **business** always stay those of the stored
  appointment — an update can neither swap the client nor move the
  appointment into another business;
- an **unchanged employee** keeps the stored `EmployeeSnapshot`; a new one is
  resolved from the business service;
- a **service already on the appointment** keeps its stored `ServiceSnapshot`,
  including its price, so rescheduling never silently re-prices a booking;
  only **newly added** services are resolved from the catalog.

An edit that moves the slot (a new date or employee, or changed services on a
still `SCHEDULED` appointment) is checked against the schedule of the employee
it ends up with, so that employee is resolved even when it doesn't change; its
stored snapshot is still kept. A kept employee is asked for with
`currentAssignee = true`: a suspended one is still resolved and its schedule
applies, and a removed one comes back as no employee, so only the business
schedule is checked. Only a newly assigned employee is rejected for being
suspended or missing. When nothing needs resolving (a note change, or
a correction of a `COMPLETED` or `NO_SHOW` appointment's existing services) no
call leaves the service and no schedule is checked, so a note can still be
edited on a day that became a day off after the booking. Otherwise
one call, `BusinessClient.getAppointmentRescheduleContext`
(`POST /api/internal/business/{id}/appointment-reschedule-context`), resolves
the employee and the added services together. Unlike the booking context it
never resolves or creates a client.

Changing the date or assigned employee reopens an eligible appointment as
`SCHEDULED`, clears `completedBy` and removes its previous checkout adjustment
and additional checkout services. Edits that keep the date and employee preserve
the recorded status, completion attribution and checkout, even when the original
date is in the past. A changed time or employee must use a future date. Other status changes happen through [Cancel appointment](cancel-appointment.md),
[Complete appointment](complete-appointment.md) and [Mark appointment as
no-show](mark-appointment-no-show.md), or the `MarkAppointmentsCompleted`
job. The response is the stored appointment, not an echo of the body.

Giving the appointment to another employee clears its `employee_removed_at` mark (set when the previous
employee's account was erased), so it is completed automatically and reminded about again, and tells the
people it concerns with one `AppointmentEvent.Reassigned` each (`recipientUserId`, `role`): the client, when they have an account, that
another specialist now has it, the new employee that they have a new appointment, and the previous
employee, unless their account was erased, that it went to someone else. Whoever made the change is not
told, so an employee who takes an appointment themselves gets no notice. When nobody is left
to tell, no event is sent.

An edit that keeps the employee but gives an upcoming appointment (`Appointment.isUpcoming`: still
`SCHEDULED` and not started) a new start or other services (`Appointment.servicesDifferFrom`, the
same services in another order are no change) tells the client with one `AppointmentEvent.Changed`:
the new start and end, the previous start, whether the services changed, and the service names. It is
sent only when the client has an account and did not make the change themselves. A note-only edit,
and any edit of a started, completed or no-show appointment, tells nobody. When the employee changes
too, the client's `Reassigned` already carries the new time, so no `Changed` is sent and the client
gets one notice. Reminders need nothing: a sent reminder is recorded for the start it was sent for,
so a moved appointment is reminded about again for its new start.

The business name and time zone come from `AppointmentSubscriptionDataSource.getBusinessSnapshot`, a plain read after both locks, done only when one of these events is sent; a business that is no longer known answers 404 and nothing is written.

It runs in two transactions, so that no lock is held during the call to
business and the booking transaction still takes its locks before its first
plain read:

1. **Check.** A short transaction reads the appointment
   (`AppointmentDataSource.get`), checks the caller's permission, that it is
   still eligible (`Appointment.requireEditable()`) and that a changed date or
   employee does not move the booking into the past. The appointment is fetched before the permission check
   so a `view`-only employee can be let through when it's their own — see
   [Managing your own resource on a `view`
   grant](../../object-permissions.md#managing-your-own-resource-on-a-view-grant).
   The change is then resolved from business, outside any transaction.
2. **Book.** The settings row is locked first
   (`AppointmentSettingsDataSource.getForUpdate`), then the appointment row
   (`getForUpdate`). If the locked appointment differs from the one checked
   in step 1 (a cancel, completion, no-show, job run or another reschedule
   committed in between), nothing is written and the route answers 409
   `TRANSACTION_CONFLICT`, so the app retries with fresh data. Otherwise the
   permission, status and date are checked again, now that the snapshot is
   taken after both locks. An edit moves the slot when it changes the date or
   employee (`AppointmentUpdate.reschedules`), or the services of an
   appointment that is still `SCHEDULED`; such an edit is checked for workday,
   worktime and overlaps against the business schedule and the employee's
   schedule. A working range whose end is before its start
   runs past midnight, and ranges that touch across days join. Historical corrections that keep the date and employee of a
   `COMPLETED` or `NO_SHOW` appointment reserve no slot and skip those booking
   checks, even when they change its services. A rescheduled appointment is
   reopened first (`AppointmentDataSource.reopen`: `SCHEDULED`, no
   `completedBy`, checkout adjustment deleted), since `update` never changes
   status, attribution or checkout. The appointment is then written.

The settings lock serializes every booking write of the business and is the
double-booking guard — the `(user_id, business_id, date_start)` index is
deliberately non-unique so a cancelled appointment doesn't block its slot.
Before this order, the permission was read before the settings lock, so a
reschedule that waited behind another booking checked overlaps against a
snapshot from before that booking committed and could take the same slot.
Lock order settings → appointment can't deadlock with the other writers: a
cancel, completion or no-show locks only the appointment, and approving a
request locks the request, then the settings. Nothing is written until every
validation has passed.

The employee can hold only one appointment at a time. `EmployeeBookings.requireFree` reads the employee's `SCHEDULED` appointments in the business, whoever booked them, around the slot widened by `inBetweenBreakInMinutes` on both sides, and rejects the booking with 422 `EMPLOYEE_BUSY` (300032) when one other than the booking itself is found. It runs after the settings lock, which serializes every booking of the business, so two bookings can't both take the same employee's time. Pending requests don't block anyone: several clients may request the same time, and once staff approve one, approving another answers `EMPLOYEE_BUSY`. The client's own other bookings are not checked: a client may take two services with two employees at once. `POST /api/appointments/slots` offers only starts that pass the same check. The check runs only when the employee, start or end changes, so editing the note of an appointment next to another one still works.

A booking that does not fit answers 422 with a `BookingServerError` body: `errorCode` and `message` keep
fields 1 and 2 of `SimpleServerError`, so older apps still decode it. `EMPLOYEE_BUSY` adds `conflicts`, the start
and end of every booking `requireFree` found, ordered by start, and `breakMinutes`, the break it kept around
them, so the app can tell an overlap from a break that is too short. `BUSINESS_TIME_NOT_ALLOWED` and
`EMPLOYEE_TIME_NOT_ALLOWED` add `workingHours`, the business's or the employee's working ranges on the
booking's start date (`Schedule.workingTimeOn`), as times of day in the business time zone. Only times are
sent, never the client, services or id of another booking.

```mermaid
flowchart TD
    Start([PUT /api/appointments/id]) --> PathCheck{path id == body.id?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Selection{services non-empty, distinct and every count > 0?}
    Selection -- No --> R422v([422 SERVICE_SELECTION_INVALID 300024])
    Selection -- Yes --> Tx1[[Transaction 1 - check]]
    Tx1 --> Get[AppointmentDataSource.get id]
    Get -- missing --> R404a([404 Error.NotFound])
    Get -- found --> Check
    subgraph Check [requireReschedulable - run in both transactions]
        Suspended{AppointmentPermissionDataSource.getPermission businessId - grant row marked suspended?}
        Suspended -- No --> Perm{caller update permission, or view permission and stored employee.userId == userId?}
        Perm -- Yes --> Stored{Appointment.requireEditable - stored status}
        Stored -- SCHEDULED, COMPLETED or NO_SHOW --> Window{stored dateEnd + 7 days before now?}
        Window -- No --> Past{date or employee changed and body.date before now?}
    end
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Perm -- No --> R404b([404 Error.OperationNotAllowed])
    Stored -- CANCELLED --> R422c([422 ALREADY_CANCELLED 300005])
    Stored -- UNRESOLVED --> R422w
    Window -- Yes --> R422w([422 APPOINTMENT_EDIT_WINDOW_CLOSED 300026])
    Past -- Yes --> R422p([422 DATE_IN_PAST 300012])
    Past -- No, in transaction 1 --> Changes{slot moves - date or employee changed, or services changed on a SCHEDULED appointment - or a service id not on the appointment?}
    Changes -- No --> Rebuild
    Changes -- Yes --> Resolve[BusinessClient.getAppointmentRescheduleContext businessId employeeId if the slot moves, addedServiceIds, currentAssignee = employee kept - no transaction, no lock]
    Resolve -- new employee missing --> R404e([404 BUSINESS_EMPLOYEE_NOT_EXISTS 200024])
    Resolve -- new employee suspended --> R422es([422 BUSINESS_EMPLOYEE_SUSPENDED 200033])
    Resolve -- service missing or foreign --> R422sv([422 BUSINESS_QUOTE_SERVICE_NOT_FOUND 200013])
    Resolve -- resolved --> Rebuild[rescheduled = checked copy with date, note, employee snapshot, services expanded per count - stored snapshots reused, keep outcome and checkout unless date or employee changed]
    Rebuild --> Tx2[[Transaction 2 - book]]
    Tx2 --> Settings[AppointmentSettingsDataSource.getForUpdate businessId - first lock]
    Settings -- missing --> R404s([404 Error.NotFound])
    Settings -- found --> Lock[AppointmentDataSource.getForUpdate id - second lock]
    Lock --> Same{locked appointment == the one checked in transaction 1?}
    Same -- No --> R409([409 TRANSACTION_CONFLICT 900001 - nothing written])
    Same -- Yes, check again --> Check
    Past -- No, in transaction 2 --> Booking{slot moves - date or employee changed, or services changed on a SCHEDULED appointment?}
    Booking -- No --> Reopen
    Booking -- Yes --> Leaving{"resolved employee.isGoneBy dateEnd - leavesAt set and before the end?"}
    Leaving -- Yes --> R422lv([422 EMPLOYEE_LEAVING 300042])
    Leaving -- No --> BizDay{settings.requireBookable - business works on date, or inside its range running past midnight?}
    BizDay -- No --> R422bd([422 BUSINESS_DATE_NOT_ALLOWED 300003])
    BizDay -- Yes --> BizTime{business ranges cover date to dateEnd, past midnight joined?}
    BizTime -- No --> R422bt([422 BUSINESS_TIME_NOT_ALLOWED 300002 + business workingHours of the date])
    BizTime -- Yes --> EmpKnown{employee schedule resolved - the employee still exists?}
    EmpKnown -- No --> SlotMoved
    EmpKnown -- Yes --> EmpDay{employee.schedule works on date, or inside its range running past midnight?}
    EmpDay -- No --> R422ed([422 EMPLOYEE_DATE_NOT_ALLOWED 300027])
    EmpDay -- Yes --> EmpTime{employee.schedule ranges cover date to dateEnd?}
    EmpTime -- No --> R422et([422 EMPLOYEE_TIME_NOT_ALLOWED 300028 + employee workingHours of the date])
    EmpTime -- Yes --> SlotMoved{employee, date or dateEnd differ from the locked appointment?}
    SlotMoved -- No --> Reopen
    SlotMoved -- Yes --> EmployeeBusy{"EmployeeBookings.requireFree - AppointmentDataSource.getEmployeeBookings businessId employee.id date - break until dateEnd + break: any SCHEDULED appointment of the employee, whoever booked it, other than this booking?"}
    EmployeeBusy -- Yes --> R422busy([422 EMPLOYEE_BUSY 300032 + conflicts and breakMinutes])
    EmployeeBusy -- No --> Reopen{update.reschedules locked?}
    Reopen -- Yes --> Reopened[AppointmentDataSource.reopen id - SCHEDULED, completedBy and resolvedAt null, checkout adjustment deleted, final_price_unscaled back to base_price_unscaled]
    Reopened --> Rewrite[AppointmentDataSource.update rescheduled - replaces services and base_price_unscaled, final price stays the adjusted one if any, employee_removed_at cleared when the employee changes, never status, checkout, createdAt or requestedAt]
    Rewrite --> Count["ClientAppointmentStatsDataSource.record locked status to SCHEDULED - a no-show taken off the client's client_appointment_stats"]
    Count --> Visit
    Reopen -- No --> Write[AppointmentDataSource.update rescheduled - replaces services and base_price_unscaled, final price stays the adjusted one if any, employee_removed_at cleared when the employee changes, never status, checkout, createdAt or requestedAt]
    Write --> Visit[eventProducer.send AppointmentEvent.ClientVisitBooked businessId client.id rescheduled dateEnd]
    Visit --> Moved{stored employee.id differs from the locked one?}
    Moved -- No --> ClientTold{"date or services changed - service ids counted, order ignored - and stored appointment SCHEDULED and not started, and client.userId set and not the caller?"}
    ClientTold -- No --> R200([200 Stored Appointment])
    ClientTold -- Yes --> BizC[AppointmentSubscriptionDataSource.getBusinessSnapshot businessId - plain read after the locks]
    BizC -- missing --> R404b3([404 Error.NotFound - rolled back])
    BizC -- found --> Changed["eventProducer.send AppointmentEvent.Changed clientUserId appointmentId businessId from to previousFrom servicesChanged timeZone businessName serviceNames"]
    Changed --> R200
    Moved -- Yes --> Biz[AppointmentSubscriptionDataSource.getBusinessSnapshot businessId - plain read after the locks]
    Biz -- missing --> R404b2([404 Error.NotFound - rolled back])
    Biz -- found --> Reassigned["Per recipient - CLIENT client.userId, EMPLOYEE new employee.userId, PREVIOUS_EMPLOYEE the previous one unless erased - when set and not the caller: eventProducer.send AppointmentEvent.Reassigned recipientUserId role appointmentId businessId from to timeZone businessName serviceNames"]
    Reassigned --> R200
```

**Consumed by:** `AppointmentEvent.ClientVisitBooked` → [business: record the client's
visit](../business/on-client-visit-booked.md). `AppointmentEvent.Reassigned` →
[notifications: tell the client and both employees](../notifications/on-appointment-reassigned.md). `AppointmentEvent.Changed` →
[notifications: tell the client](../notifications/on-appointment-changed.md).
