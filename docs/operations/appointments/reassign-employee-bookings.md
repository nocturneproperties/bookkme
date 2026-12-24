# Move an employee's bookings to another employee

`POST /api/appointments/reassign/{businessId}` → `ReassignEmployeeBookings`

Moves every upcoming `SCHEDULED` appointment and every `PENDING` request of one employee in a business to
another, for example when the first one leaves, was suspended, or deleted their account. The body
(`EmployeeReassignment`) carries `fromEmployeeId` and `toEmployeeId`. The first employee can be anyone the rows
name: active, suspended, removed from the business or with an erased account. Only the second one is resolved
from the business.

Each booking moves only if it fits: it ends before the new employee leaves the business (`Employee.leavesAt`, set
while their account deletion is scheduled), the business schedule and the new employee's schedule
(`AppointmentSettings.requireBookable`), and the new employee free at that time, break included. A booking that
does not fit stays with the first employee and nothing is cancelled. The answer (`ReassignmentResult`) counts
the moved appointments and requests and lists the others as `ReassignmentResult.NotMovedBooking(id, errorCode)`,
with the code the same check answers on a single booking: `BUSINESS_DATE_NOT_ALLOWED` (300003), `BUSINESS_TIME_NOT_ALLOWED`
(300002), `EMPLOYEE_DATE_NOT_ALLOWED` (300027), `EMPLOYEE_TIME_NOT_ALLOWED` (300028), `EMPLOYEE_BUSY` (300032) or `EMPLOYEE_LEAVING` (300042).

- Bookings are checked in date order, appointments first. An appointment just moved counts against the later
  ones, so two overlapping appointments of the first employee never both land on the second.
- Requests are checked against the new employee's appointments, including the ones just moved, never against
  other requests, as when a request is created.
- The new employee's booked ranges are read once, for the span of all held bookings widened by the break, and
  checked in memory with `BookedRange.blocks`, not with one query per booking.
- Moving keeps every snapshot but the employee: the client, services, prices and dates stay. Each moved row gets
  the new employee's id, user id and name (encrypted under their key) and loses `employee_removed_at`.
- There is no cap per call. The locking reads return only ids, the rows are read with one query per table and
  written with one `UPDATE` per table, so the cost grows with the number of upcoming bookings of one employee in
  one business.
- The caller needs the appointments `update` grant. Unlike a single edit, `view` on one's own bookings is not
  enough, since the move also writes bookings to another employee's calendar.

```mermaid
flowchart TD
    Start([POST /api/appointments/reassign/businessId]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> SameEmp{fromEmployeeId == toEmployeeId?}
    SameEmp -- Yes --> R422same([422 REASSIGN_SAME_EMPLOYEE 300041 - no transaction])
    SameEmp -- No --> Tx1[[Transaction 1 - permission]]
    Tx1 --> Suspended{AppointmentPermissionDataSource.getPermission businessId - grant row marked suspended?}
    Suspended -- Yes --> R403([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{update permission?}
    Perm -- No --> R404p([404 Error.OperationNotAllowed])
    Perm -- Yes --> Target[BusinessClient.getAppointmentRescheduleContext businessId toEmployeeId, no services, currentAssignee = false - no transaction]
    Target -- missing --> R404e([404 BUSINESS_EMPLOYEE_NOT_EXISTS 200024])
    Target -- suspended --> R422es([422 BUSINESS_EMPLOYEE_SUSPENDED 200033])
    Target -- resolved --> Tx2[[Transaction 2 - move]]
    Tx2 --> Settings[AppointmentSettingsDataSource.getForUpdate businessId - first lock]
    Settings -- missing --> R404s([404 Error.NotFound])
    Settings -- found --> LockA["AppointmentDataSource.getUpcomingIdsOfEmployeeForUpdate - SCHEDULED, date_start after now, by date"]
    LockA --> LockR["AppointmentRequestDataSource.getPendingIdsOfEmployeeForUpdate - PENDING, date_start after now, by date"]
    LockR --> Perm2{getPermission again - update?}
    Perm2 -- No --> R404p
    Perm2 -- Yes --> Read[getAllByIds for both, sorted by date]
    Read --> Booked[AppointmentDataSource.getEmployeeBookings businessId toEmployeeId over the held span widened by the break - skipped when nothing is held]
    Booked --> Biz[AppointmentSubscriptionDataSource.getBusinessSnapshot businessId]
    Biz -- missing --> R404b([404 Error.NotFound - nothing written])
    Biz -- found --> Loop[[for each appointment, then each request, in date order]]
    Loop --> Leaving{"new employee.isGoneBy dateEnd?"}
    Leaving -- Yes --> KeepLeaving[kept with EMPLOYEE_LEAVING 300042]
    KeepLeaving --> Loop
    Leaving -- No --> Bookable{settings.requireBookable date dateEnd new employee schedule}
    Bookable -- refused --> Keep[kept with its error code]
    Bookable -- fits --> Busy{"any booked range of the new employee blocks it, break included?"}
    Busy -- Yes --> KeepBusy[kept with EMPLOYEE_BUSY 300032]
    Busy -- No --> Take[moved - an appointment joins the booked ranges]
    Keep --> Loop
    KeepBusy --> Loop
    Take --> Loop
    Loop -- done --> Write[moveToEmployee on appointments, then on requests - one UPDATE each, scoped by business_id, employee_removed_at cleared, request edited_at set to now]
    Write --> Events[[events per moved booking, in the transaction]]
    Events --> Reassigned["appointment: one AppointmentEvent.Reassigned each to the client, the new employee and the previous one, caller left out, previous one left out when erased"]
    Events --> RequestEvents["request: RequestResolved to the previous employee unless erased, RequestCreated to the new one unless the caller, RequestUpdated to the client with employeeChanged unless the caller"]
    Reassigned --> R200([200 ReassignmentResult])
    RequestEvents --> R200
```

A conflict with another write (MariaDB 1020 on a locked row) re-runs transaction 2 up to three times and then
answers 409 `TRANSACTION_CONFLICT` (900001).

**Consumed by:** `AppointmentEvent.Reassigned` → [notifications](../notifications/on-appointment-reassigned.md),
`AppointmentEvent.RequestResolved` → [notifications](../notifications/on-appointment-request-resolved.md),
`AppointmentEvent.RequestCreated` → [notifications](../notifications/on-appointment-request-created.md),
`AppointmentEvent.RequestUpdated` → [notifications](../notifications/on-appointment-request-updated.md).
