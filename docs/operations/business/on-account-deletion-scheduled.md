# React to a scheduled account deletion

`AuthEvent.AccountDeletionScheduled` → `UpdateEmployeeDeparture(userId)`

Produced by [Delete account](../authorization/delete-account.md) (`reminder = false`) and by the
[`auth-handleScheduledDeletions` job](../scheduled-jobs.md) 2 days and 1 day before the deletion
(`reminder = true`). Every one of them is handled the same way: the event's own date is not used;
business asks auth for the user's current deletion through `GET /api/internal/account-deletion/{userId}`,
because this event and [a cancellation](on-account-deletion-cancelled.md) come on two topics and can be
handled in either order. While a deletion is pending, the user's employee rows in businesses they don't
own get `employee.leaves_at = deletesAt`; when auth reports none, the rows are cleared as on a
cancellation. The business is told only when a row changes, so the reminders tell nobody again, while a
deletion asked for before this reaction existed is announced by its first reminder.

From then on the employee is left out of `GET /api/business/{businessId}/employee/bookable`, client
booking refuses them with `BUSINESS_EMPLOYEE_LEAVING` (200062) at any date
([Get appointment booking context](get-appointment-booking-context.md)), and the staff paths in
appointments refuse a slot ending after `leavesAt` with `EMPLOYEE_LEAVING` (300042). Staff read
`Employee.leavesAt` (field 14) to show who is leaving. A business the user owns is skipped: it is
deleted with the account.

Recipients per business: the owner plus every user with a non-suspended appointments update grant
(`BusinessPermissionDataSource.getUserIdsAllowedToUpdate`), minus the leaving user. They are told
in every business where the user works, whether or not the employee has bookings there, so the
"stays" notice of [a cancelled deletion](on-account-deletion-cancelled.md) reaches the same people.

```mermaid
flowchart TD
    Start([AuthEvent.AccountDeletionScheduled userId deletesAt reminder]) --> Auth["GetAccountDeletion userId - auth internal route, outside the transaction"]
    Auth -- failed --> Retry([Failure - retried through the DLT, then parked])
    Auth -- "deletesAt null" --> Cancelled([Handled as in React to a cancelled account deletion])
    Auth -- deletesAt --> Tx[[Begin transaction]]
    Tx --> Lock[EmployeeDataSource.getEmployeesOfUserForUpdate userId - locks every employee row of the user]
    Lock --> Changed{"rows whose leavesAt is not deletesAt?"}
    Changed -- none --> Done([Commit - nothing changed, nobody told])
    Changed -- some --> Businesses["BusinessDataSource.getBusinessesByIds - keep the businesses whose ownerId is not userId"]
    Businesses --> Left{any left?}
    Left -- No --> Done
    Left -- Yes --> Managers["BusinessPermissionDataSource.getUserIdsAllowedToUpdate businessIds APPOINTMENTS - non-suspended employees only"]
    Managers --> Write["EmployeeDataSource.setLeavesAt employeeIds deletesAt - one UPDATE"]
    Write --> Events["Per business, per recipient owner + managers - userId: eventProducer.send BusinessEvent.EmployeeLeaving recipientUserId employeeUserId employeeId employeeName businessId businessName leavesAt timeZone - outbox row sealed under the employee's key"]
    Events --> Commit([Commit])
```

**Consumed by:** `BusinessEvent.EmployeeLeaving` →
[notifications: tell the business an employee is leaving](../notifications/on-employee-leaving.md).
