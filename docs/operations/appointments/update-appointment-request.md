# Edit appointment request

`PUT /api/appointments/request/{id}` → `UpdateAppointmentRequest`

Edits a `PENDING` request: date, employee and services. Staff use it to give a request to another
employee, for example one left without an employee after its employee deleted their account, or to agree a
different time with the client before approving it. The body (`AppointmentRequestUpdate`) carries only ids:
`employeeId` and `services` as `RequestedService(serviceId, count)`.

- The **client**, the **note** (the client's own words, which only the client sets) and the **business** always
  stay those of the stored request.
- An **unchanged employee** keeps the stored `EmployeeSnapshot`; a new one is resolved from the business.
- A **service already on the request** keeps its stored `ServiceSnapshot` and price; only **newly added**
  services are resolved from the catalog.
- `editedAt` is set to now when the date, the employee or the services change (the same services in another
  order are no change); an edit that changes nothing keeps it.

It runs like [Update appointment](update-appointment.md), in two transactions with the call to business
between them:

1. **Check.** `AppointmentRequestDataSource.get`, the caller's permission (`update`, or `view` on their own
   request), `AppointmentRequest.requirePending()`, and the date not in the past. The change is then resolved
   with `BusinessClient.getAppointmentRescheduleContext`, outside any transaction, when the slot moves (a new
   date or employee, or other services) or a service is added. A kept employee is asked for with
   `currentAssignee = true`, so a removed one comes back as no employee and only the business schedule is
   checked; a new employee that is missing or suspended is refused.
2. **Book.** Settings `getForUpdate` first, then the request `getForUpdate`. A request that changed since step
   1 answers 409 `TRANSACTION_CONFLICT` and nothing is written. The step 1 checks run again on the locked row,
   then `settings.requireBookable` with the employee's schedule when it was resolved, and
   `EmployeeBookings.requireFree` when the employee, start or end changes. The business snapshot is read
   (a missing business answers 404), then the request is written with `AppointmentRequestDataSource.update`,
   which replaces its services and clears `employee_removed_at` when the employee changes. The answer's
   `conflicts` lists the scheduled appointments still blocking the request (`RequestConflicts.attachTo`), which an
   edit that keeps its employee and time can leave.

Events, in the booking transaction:

- `ClientVisitBooked` with the edited end, as on creation.
- When the employee changes: `RequestResolved` to the previous employee, so their devices remove the
  new-request push (skipped when their account was erased), and `RequestCreated` to the new one, unless they
  made the change themselves.
- `RequestUpdated` to the client when the date, the employee or the services changed (the same services in
  another order are no change), unless the client made the edit: the request's services, business, new and
  previous time, and whether the services and the employee changed. An edit that changes nothing tells nobody.

A booking that does not fit answers 422 with a `BookingServerError` body: `errorCode` and `message` keep
fields 1 and 2 of `SimpleServerError`, so older apps still decode it. `EMPLOYEE_BUSY` adds `conflicts`, the start
and end of every booking `requireFree` found, ordered by start, and `breakMinutes`, the break it kept around
them, so the app can tell an overlap from a break that is too short. `BUSINESS_TIME_NOT_ALLOWED` and
`EMPLOYEE_TIME_NOT_ALLOWED` add `workingHours`, the business's or the employee's working ranges on the
booking's start date (`Schedule.workingTimeOn`), as times of day in the business time zone. Only times are
sent, never the client, services or id of another booking.

```mermaid
flowchart TD
    Start([PUT /api/appointments/request/id]) --> PathCheck{path id == body.id?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Selection{services non-empty, distinct and every count > 0?}
    Selection -- No --> R422v([422 SERVICE_SELECTION_INVALID 300024])
    Selection -- Yes --> Tx1[[Transaction 1 - check]]
    Tx1 --> Get[AppointmentRequestDataSource.get id]
    Get -- missing --> R404a([404 Error.NotFound])
    Get -- found --> Check
    subgraph Check [requireEditable - run in both transactions]
        Suspended{AppointmentPermissionDataSource.getPermission businessId - grant row marked suspended?}
        Suspended -- No --> Perm{caller update permission, or view permission and request employee.userId == userId?}
        Perm -- Yes --> Status{AppointmentRequest.requirePending}
        Status -- PENDING --> Past{body.date before now?}
    end
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Perm -- No --> R404b([404 Error.OperationNotAllowed])
    Status -- APPROVED --> R422ap([422 REQUEST_ALREADY_APPROVED 300008])
    Status -- DECLINED or CANCELLED --> R422dc([422 REQUEST_ALREADY_DECLINED 300007])
    Past -- Yes --> R422p([422 DATE_IN_PAST 300012])
    Past -- No, in transaction 1 --> Changes{slot moves - date, employee or service counts changed - or a service id not on the request?}
    Changes -- No --> Rebuild
    Changes -- Yes --> Resolve[BusinessClient.getAppointmentRescheduleContext businessId employeeId if the slot moves, addedServiceIds, currentAssignee = employee kept - no transaction, no lock]
    Resolve -- new employee missing --> R404e([404 BUSINESS_EMPLOYEE_NOT_EXISTS 200024])
    Resolve -- new employee suspended --> R422es([422 BUSINESS_EMPLOYEE_SUSPENDED 200033])
    Resolve -- service missing or foreign --> R422sv([422 BUSINESS_QUOTE_SERVICE_NOT_FOUND 200013])
    Resolve -- resolved --> Rebuild[edited = checked copy with date, employee snapshot, services expanded per count - stored snapshots reused, client, note and business kept - editedAt = now when date, employee or services changed]
    Rebuild --> Tx2[[Transaction 2 - book]]
    Tx2 --> Settings[AppointmentSettingsDataSource.getForUpdate businessId - first lock]
    Settings -- missing --> R404s([404 Error.NotFound])
    Settings -- found --> Lock[AppointmentRequestDataSource.getForUpdate id - second lock]
    Lock -- missing --> R404l([404 Error.NotFound])
    Lock --> Same{locked request == the one checked in transaction 1?}
    Same -- No --> R409([409 TRANSACTION_CONFLICT 900001 - nothing written])
    Same -- Yes, check again --> Check
    Past -- No, in transaction 2 --> Leaving{"resolved employee.isGoneBy dateEnd - leavesAt set and before the end?"}
    Leaving -- Yes --> R422lv([422 EMPLOYEE_LEAVING 300042])
    Leaving -- No --> Bookable{settings.requireBookable date dateEnd employee schedule if resolved}
    Bookable -- business date --> R422bd([422 BUSINESS_DATE_NOT_ALLOWED 300003])
    Bookable -- business time --> R422bt([422 BUSINESS_TIME_NOT_ALLOWED 300002 + business workingHours of the date])
    Bookable -- employee date --> R422ed([422 EMPLOYEE_DATE_NOT_ALLOWED 300027])
    Bookable -- employee time --> R422et([422 EMPLOYEE_TIME_NOT_ALLOWED 300028 + employee workingHours of the date])
    Bookable -- fits --> SlotMoved{employee, date or dateEnd differ from the locked request?}
    SlotMoved -- Yes --> Busy{"EmployeeBookings.requireFree - any SCHEDULED appointment of the employee around the slot, break included?"}
    Busy -- Yes --> R422busy([422 EMPLOYEE_BUSY 300032 + conflicts and breakMinutes])
    Busy -- No --> Biz
    SlotMoved -- No --> Biz[AppointmentSubscriptionDataSource.getBusinessSnapshot businessId - plain read after the locks]
    Biz -- missing --> R404bz([404 Error.NotFound])
    Biz -- found --> Write[AppointmentRequestDataSource.update edited - replaces services, writes edited_at, employee_removed_at cleared when the employee changes]
    Write --> Visit[eventProducer.send AppointmentEvent.ClientVisitBooked businessId client.id dateEnd]
    Visit --> Moved{employee changed?}
    Moved -- Yes --> Erased{previous employee erased?}
    Erased -- No --> Resolved[eventProducer.send AppointmentEvent.RequestResolved id previous employee.userId]
    Erased -- Yes --> SelfTaken
    Resolved --> SelfTaken{new employee is the caller?}
    SelfTaken -- No --> Created[eventProducer.send AppointmentEvent.RequestCreated to the new employee]
    SelfTaken -- Yes --> ClientActor
    Created --> ClientActor
    Moved -- No --> ClientActor{"client is the caller, or date, employee and services - ids counted, order ignored - all unchanged?"}
    ClientActor -- No --> Updated[eventProducer.send AppointmentEvent.RequestUpdated clientUserId requestId businessId from to timeZone businessName serviceNames previousFrom servicesChanged employeeChanged]
    ClientActor -- Yes --> Conflicts
    Updated --> Conflicts[RequestConflicts.attachTo - AppointmentDataSource.getBlocking, break included]
    Conflicts --> R200([200 Edited request with conflicts])
```

**Consumed by:** `AppointmentEvent.ClientVisitBooked` → [business](../business/on-client-visit-booked.md),
`AppointmentEvent.RequestResolved` → [notifications](../notifications/on-appointment-request-resolved.md),
`AppointmentEvent.RequestCreated` → [notifications](../notifications/on-appointment-request-created.md),
`AppointmentEvent.RequestUpdated` → [notifications](../notifications/on-appointment-request-updated.md).
