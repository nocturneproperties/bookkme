# Update employee

`PUT /api/business/{businessId}/employee/{id}` → `UpdateEmployee`

A full-record replace covering profile fields, schedule and provided
services in one write. The body is `EmployeeUpdateModel`, not `Employee`:
permissions are not editable here (they change only through [Set employee
permissions](set-employee-permissions.md), which is restricted to the
business owner and publishes `EmployeePermissionsChanged`). Its proto field
numbers match `Employee`'s, so a client still sending a full `Employee`
decodes cleanly and the extra fields are ignored. The target employee is
looked up by `(businessId, id)` before the write, so a caller holding
`EMPLOYEES.update` on one business cannot edit another business's employee
by id. Every check on the body alone (names, phone, email, schedule) runs
before the transaction, so a rejected body never takes a connection and
answers 422 even to a caller without the permission. The first name takes
2 to 512 characters and the last name 0 to 512, so it may be empty or a
single letter, as sign-up allows. The optional `label` (the employee's role,
such as "Senior stylist") is trimmed, a blank one is stored as none, and it
takes at most 100 characters. Like every other field it is replaced: a body
without a label clears it. An employee without `EMPLOYEES.update` can't
change their own label, since the whole route needs that permission.

`scheduleFollowing` says what the employee takes from the business
schedule; a body without it (`null`, older apps) keeps the stored value.
`ScheduleFollowing.scheduleFor` builds the schedule to store from the body
and the business schedule: `OWN` stores the body's schedule, `WORKING_WEEK`
stores the business working week (`Schedule.workingWeek()`) with the
employee's own days off and extra working days from the body, and `FULL`
stores an exact copy of the business schedule, days off and extra working
days included, whatever the body carries. Every later
[Update business](update-business.md) schedule replaces the followed part
again. An employee who keeps the same mode must send a schedule that already
equals what would be stored (`Schedule.sameAs`, order of ranges ignored), or
the route answers 422 `BUSINESS_EMPLOYEE_SCHEDULE_FOLLOWS_BUSINESS` (200070):
a `WORKING_WEEK` employee may change only their days off and extra working
days, a `FULL` employee nothing, so one who needs a vacation switches to
`WORKING_WEEK` first. A body that changes the mode is never refused for its
schedule: switching to a following mode replaces the followed part, and
switching to `OWN` keeps the body's schedule as the employee's own. The business
row is locked (`lockBusiness(businessId, RowLock.EXCLUSIVE)`) as the
transaction's first statement, so the business hours read here can't predate
a concurrent business update.

`schedule.extraWorkDays` opens single dates outside the employee's weekly
hours, each with its own hours, with the same rules as the business's (see
[Update business](update-business.md)): at most 30, one per date, each with
at least one range, a workday even inside a day-off range, and its hours
replace the weekday's hours on that date. A date before today in the
business time zone is refused unless the employee already has it. A client
can book an extra working day only when the business and the employee both
open it.

```mermaid
flowchart TD
    Start([PUT /api/business/businessId/employee/id]) --> PathCheck{path businessId/id == body businessId/id?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> NameCheck{name 2-512 chars and lastName 0-512 chars?}
    NameCheck -- No --> R422a([422 BUSINESS_EMPLOYEE_VALIDATION_ERROR 200021])
    NameCheck -- Yes --> PhoneCheck{phone valid, if present?}
    PhoneCheck -- No --> R422a
    PhoneCheck -- Yes --> EmailCheck{email valid, if present?}
    EmailCheck -- No --> R422a
    EmailCheck -- Yes --> LabelCheck{label trimmed, blank as none, at most 100 chars?}
    LabelCheck -- No --> R422a
    LabelCheck -- Yes --> WorkHours{any active day with empty workingTime?}
    WorkHours -- Yes --> R422b([422 BUSINESS_EMPLOYEE_ACTIVE_DAY_WITHOUT_WORK_HOURS 200022])
    WorkHours -- No --> EmptyRange{schedule.hasEmptyWorkHour - any range with from == to?}
    EmptyRange -- Yes --> R422e([422 BUSINESS_EMPLOYEE_EMPTY_WORK_HOUR_RANGE 200043])
    EmptyRange -- No --> DayOffRange{any dayOff.start > end?}
    DayOffRange -- Yes --> R422c([422 BUSINESS_EMPLOYEE_INVALID_DAY_OFF_RANGE 200023])
    DayOffRange -- No --> ExtraHours{schedule.hasExtraWorkDayWithoutHours?}
    ExtraHours -- Yes --> R422x1([422 BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS 200075])
    ExtraHours -- No --> ExtraDuplicate{schedule.hasDuplicateExtraWorkDay - two on one date?}
    ExtraDuplicate -- Yes --> R422x3([422 BUSINESS_EMPLOYEE_DUPLICATE_EXTRA_WORK_DAY 200077])
    ExtraDuplicate -- No --> ExtraLimit{schedule.hasTooManyExtraWorkDays - more than 30?}
    ExtraLimit -- Yes --> R422x4([422 BUSINESS_EMPLOYEE_EXTRA_WORK_DAYS_LIMIT_REACHED 200078])
    ExtraLimit -- No --> Tx[[Begin transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness businessId EXCLUSIVE - FOR UPDATE, first statement of the transaction, gives the time zone]
    Lock --> BusinessFound{business found?}
    BusinessFound -- No --> R404nf([404 Error.NotFound])
    BusinessFound -- Yes --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller EMPLOYEES.update?}
    Perm -- No --> R404a([404 Error.OperationNotAllowed])
    Perm -- Yes --> Lookup[EmployeeDataSource.getEmployee businessId, id]
    Lookup --> Found{employee found in this business?}
    Found -- No --> R404b([404 Error.NotFound])
    Found -- Yes --> ExtraPast{body extraWorkDatesBefore today in the business time zone all among the stored employee's?}
    ExtraPast -- No --> R422x2([422 BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_IN_PAST 200076])
    ExtraPast -- Yes --> Follows{body.scheduleFollowing, or the stored value when null, is OWN?}
    Follows -- Yes --> Update[EmployeeDataSource.updateEmployee model with the schedule to store]
    Follows -- No --> Business[BusinessDataSource.getBusinessById businessId - schedule = scheduleFollowing.scheduleFor body schedule, business schedule]
    Business --> Same{mode unchanged and body schedule not sameAs the schedule to store?}
    Same -- Yes --> R422f([422 BUSINESS_EMPLOYEE_SCHEDULE_FOLLOWS_BUSINESS 200070])
    Same -- No --> Update
    Update --> R200([200 Updated Employee with its permissions, via EmployeeEntity.grants, and scheduleFollowing])
```
