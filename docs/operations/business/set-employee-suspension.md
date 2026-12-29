# Set employee suspension

`PUT /api/business/{businessId}/employee/{id}/suspension` → `SetEmployeeSuspension`

Suspends an employee (`suspended = true`) or reinstates a suspended one
(`suspended = false`). The body, `EmployeeSuspensionRequest`, has a single
`suspended` field (proto field 1). Suspension is stored as
`employee.suspended_at` (`Employee.suspendedAt`, stamped with the current
time, cleared on reinstatement). The employee's grants in
`business_permission_grants` are **not** touched: `getPermission` joins
the employee row and throws `403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED
(200034)` for a suspended caller, so every permission-gated operation
rejects them with a code the client can detect, with no change of its own.
`getViewer` (which only fills in `Business.permissions` / `employeeId` /
`clientId`) reports `NONE` permissions and a null `employeeId` instead. Reinstating restores exactly the grants they had. See
[Suspending an employee](../../object-permissions.md#suspending-an-employee).
The business also disappears from the employee's own business list
(`BusinessDataSource.getUserBusinesses` skips suspended employments and
returns a null `dashboardId` if it pointed there) until they are reinstated.
A suspended employee also cannot be booked by clients — see [Get
appointment booking context](#booking) below.

Only the business owner (`BusinessDataSource.isOwner`) can suspend or
reinstate; a non-owner gets 404 like any other permission failure. The
owner's own employee record cannot be suspended. Requesting the state the
employee is already in is a no-op that returns the employee unchanged and
publishes nothing.

The appointments service keeps its own copy of the appointments grant, so
the change is published as the existing
`BusinessEvent.EmployeePermissionsChanged` carrying the employee's stored
permissions plus `suspended = employee.isSuspended`, which appointments
stores so its own routes answer 403 `BUSINESS_EMPLOYEE_ACCESS_SUSPENDED`
too. No dedicated suspension event
or handler exists. The employee's dashboard (`GET dashboard`) also stops
resolving to the business while suspended (404, as with no dashboard set).

Suspended employees don't count toward the business's employee limit
(`max_employees`, 100 unless an operator stored another value), so suspending
someone frees a place. Reinstating counts the active employees under an
exclusive business lock and is refused while the business is full.

Suspending is refused with `422 BUSINESS_EMPLOYEE_HAS_UPCOMING_BOOKINGS
(200063)` while the employee still has `SCHEDULED` appointments or `PENDING`
requests in the business that start later, so nothing is left with someone
clients can no longer reach. The owner moves them with
[`POST /api/appointments/reassign/{businessId}`](../appointments/reassign-employee-bookings.md)
first; that route moves exactly the bookings counted here. Business asks
appointments with the internal
`GET /api/internal/bookings/business/{businessId}/employee/{employeeId}`
(`GetEmployeeUpcomingBookings`), outside any transaction: a first, read-only
transaction checks the owner and the employee, then appointments is asked,
then the locking transaction repeats the checks and writes. Reinstating, or
suspending an employee who is already suspended, asks nothing. A booking made
between the question and the commit is not caught: it shows as an appointment
of a suspended employee, and the reassign route moves it like any other.

```mermaid
flowchart TD
    Start([PUT /api/business/businessId/employee/id/suspension]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Suspending{suspended = true?}
    Suspending -- No --> Tx
    Suspending -- Yes --> CheckTx[[Check transaction - no locks]]
    CheckTx --> CheckOwner{BusinessDataSource.isOwner caller, businessId?}
    CheckOwner -- No --> R404c([404 Error.OperationNotAllowed])
    CheckOwner -- Yes --> CheckLookup[EmployeeDataSource.getEmployee businessId, id]
    CheckLookup -- not found --> R404d([404 Error.NotFound])
    CheckLookup -- found --> CheckOwnerEmp{employee is the owner?}
    CheckOwnerEmp -- Yes --> R422oc([422 BUSINESS_OWNER_SUSPENSION_NOT_ALLOWED 200032])
    CheckOwnerEmp -- No --> Already{employee.isSuspended?}
    Already -- Yes --> Tx
    Already -- No --> Ask["Outside a transaction - GetEmployeeUpcomingBookings, GET /api/internal/bookings/business/businessId/employee/id"]
    Ask -- call failed --> R500([500])
    Ask --> HasBookings{appointments > 0 or requests > 0?}
    HasBookings -- Yes --> R422b([422 BUSINESS_EMPLOYEE_HAS_UPCOMING_BOOKINGS 200063])
    HasBookings -- No --> Tx[[Begin locking transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness businessId EXCLUSIVE - first statement, gives LockedBusiness.limits]
    Lock -- not found --> R404nf([404 Error.NotFound])
    Lock -- locked --> PermCheck{BusinessDataSource.isOwner caller, businessId?}
    PermCheck -- No --> R404a([404 Error.OperationNotAllowed])
    PermCheck -- Yes --> Lookup[EmployeeDataSource.getEmployee businessId, id]
    Lookup --> Found{employee found?}
    Found -- No --> R404b([404 Error.NotFound])
    Found -- Yes --> Owner{BusinessDataSource.isOwner employee.userId, businessId?}
    Owner -- Yes --> R422o([422 BUSINESS_OWNER_SUSPENSION_NOT_ALLOWED 200032])
    Owner -- No --> Same{employee.isSuspended == suspended?}
    Same -- Yes --> R200a([200 Employee unchanged])
    Same -- No --> Reinstate{reinstating and EmployeeDataSource.countActiveEmployees businessId >= limits.maxEmployees?}
    Reinstate -- Yes --> R422l([422 BUSINESS_EMPLOYEES_LIMIT_REACHED 200044])
    Reinstate -- No --> Set[EmployeeDataSource.setSuspendedAt id, now or null - findByIdAndUpdate row lock]
    Set --> Event[eventProducer.send BusinessEvent.EmployeePermissionsChanged updated.permissions, suspended = updated.isSuspended, occurredAt = now]
    Event --> R200([200 Employee with updated suspendedAt])
```

<a id="booking"></a>
## Effect on booking

`GetAppointmentBookingContext` (the internal
`POST /api/internal/business/{id}/appointment-booking-context` route that
`CreateAppointmentRequest` calls) rejects a suspended employee with
`422 BUSINESS_EMPLOYEE_SUSPENDED (200033)` right after resolving the
employee, before the client record is looked up or created. The appointments
service passes that error straight through to the client.

**Consumed by:** `BusinessEvent.EmployeePermissionsChanged` → [appointments:
sync employee permissions](../appointments/on-employee-permissions-changed.md).
