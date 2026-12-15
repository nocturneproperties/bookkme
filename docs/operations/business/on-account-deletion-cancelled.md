# React to a cancelled account deletion

`AuthEvent.AccountDeletionCancelled` → `UpdateEmployeeDeparture(userId)`

Produced by [Cancel account deletion](../authorization/cancel-account-deletion.md). Like
[a scheduled deletion](on-account-deletion-scheduled.md), it asks auth for the user's current deletion
through `GET /api/internal/account-deletion/{userId}` instead of trusting the event, so a late
"scheduled" event handled after this one cannot mark the employee as leaving again, and a cancellation
followed by a new deletion request keeps the employee leaving. When auth reports none, it clears
`employee.leaves_at` on the user's employee rows in businesses they don't own, so clients can book
them again, and tells the same people who were told the employee is leaving
([React to a scheduled account deletion](on-account-deletion-scheduled.md)) that the employee
stays. Only rows that were marked as leaving are changed and announced, so a user who was never
marked tells nobody.

```mermaid
flowchart TD
    Start([AuthEvent.AccountDeletionCancelled userId]) --> Auth["GetAccountDeletion userId - auth internal route, outside the transaction"]
    Auth -- failed --> Retry([Failure - retried through the DLT, then parked])
    Auth -- deletesAt --> Scheduled([Handled as in React to a scheduled account deletion])
    Auth -- "deletesAt null" --> Tx[[Begin transaction]]
    Tx --> Lock[EmployeeDataSource.getEmployeesOfUserForUpdate userId - locks every employee row of the user]
    Lock --> Changed{"rows with leavesAt set?"}
    Changed -- none --> Done([Commit - nothing changed, nobody told])
    Changed -- some --> Businesses["BusinessDataSource.getBusinessesByIds - keep the businesses whose ownerId is not userId"]
    Businesses --> Left{any left?}
    Left -- No --> Done
    Left -- Yes --> Managers["BusinessPermissionDataSource.getUserIdsAllowedToUpdate businessIds APPOINTMENTS - non-suspended employees only"]
    Managers --> Write["EmployeeDataSource.setLeavesAt employeeIds null - one UPDATE"]
    Write --> Events["Per business, per recipient owner + managers - userId: eventProducer.send BusinessEvent.EmployeeStaying recipientUserId employeeUserId employeeId employeeName businessId businessName - outbox row sealed under the employee's key"]
    Events --> Commit([Commit])
```

**Consumed by:** `BusinessEvent.EmployeeStaying` →
[notifications: tell the business the employee stays](../notifications/on-employee-staying.md).
