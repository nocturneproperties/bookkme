# React to a cancelled account deletion

`AuthEvent.AccountDeletionCancelled` → `UpdateEmployeeDeparture(userId, leavesAt = null)`

Produced by [Cancel account deletion](../authorization/cancel-account-deletion.md). Clears
`employee.leaves_at` on the user's employee rows in businesses they don't own, so clients can book
them again, and tells the same people who were told the employee is leaving
([React to a scheduled account deletion](on-account-deletion-scheduled.md)) that the employee
stays. Only rows that were marked as leaving are changed and announced, so a user who was never
marked tells nobody.

```mermaid
flowchart TD
    Start([AuthEvent.AccountDeletionCancelled userId]) --> Tx[[Begin transaction]]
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
