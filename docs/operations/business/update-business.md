# Update business

`PUT /api/business/{id}` → `UpdateBusiness`

Partial update: every field on `BusinessUpdateModel` is nullable and only
non-null fields are applied. String fields are silently truncated to the
entity's max length rather than rejected, except `currencyCode`, which is
validated. Publishes `BusinessEvent.Updated`
so other services (appointments' business snapshot, in particular) stay in
sync.

The currency is locked once the business has a service: every service price
and every appointment snapshot taken from it is denominated in it, and money
in two currencies cannot be summed. Re-sending the stored currency is a no-op
and always allowed, so clients that send the full model keep working.
Every update runs `lockBusiness(id, RowLock.EXCLUSIVE)`
(`SELECT … FOR UPDATE`) first, waiting for every
`CreateService`/`UpdateService` holding `RowLock.SHARED` on the same row, and
for an [Update employee](update-employee.md) that follows the business
schedule (`scheduleFollowing` other than `OWN`) and reads it under the same
lock.
Lock first: the business row lock is the transaction's first statement,
before the permission lookup. InnoDB fixes a REPEATABLE READ snapshot at the
first plain read, so taking the lock first makes every later plain read see
whatever the previous lock holder committed; locking after a plain read would
leave the checks on a stale snapshot (`BusinessRowLockMariaDbTest`).
The stored-currency checks run after the permission check, so a caller
without access learns nothing beyond the 404 it would get anyway.

A stored currency that `CurrencyValidator` rejects (written before currency
validation existed, e.g. `usd`) does not lock: its prices cannot be in that
currency, and without this the business could neither price services nor
repair its currency.

A request that carries `schedule` also sets `business.schedule_set`
(`Business.scheduleSet`), even when the hours sent equal the stored ones:
keeping the default week on purpose counts as setting it. A request without
`schedule` leaves the flag as it is, and nothing ever clears it, so the app
can tell hours the owner chose from the default nobody looked at.

A sent schedule is also copied to every employee of the business who follows
it (`Employee.scheduleFollowing`), in the same transaction, through
`EmployeeDataSource.replaceScheduleOfFollowers`, which locks the followers'
rows first. `WORKING_WEEK` followers get its working week (the weekdays and
their hours) and keep their own days off and extra working days. `FULL`
followers get an exact copy: the working week, the business days off and its
extra working days, so a working Sunday opened on the business opens for them
too (business days off already block every booking, but an extra working day
opens a date only for the employees who open it as well). It
never changes the schedule of an employee who doesn't follow it, not even one
with no working days: an owner may leave an employee without working days on
purpose so they can't be booked. Copying needs no event, since appointments
reads an employee's schedule from business when it books. The owner follows
fully (`FULL`) from [Create business](create-business.md) on; an employee who
[joins](join-business.md) doesn't (`OWN`), and gets the business's working week once.
A working range whose start equals its
end is rejected; it would cover no time, since only an end before the start
runs past midnight.

The schedule and retention checks read nothing from the database, so they run
before the transaction opens, and an invalid body answers 422 before the
business is locked or the permission is read.

`schedule.extraWorkDays` opens single dates outside the weekly hours, such as
a working Sunday before the holidays, each with its own hours. An extra
working day is a workday even inside a day-off range, and on an open weekday
its hours replace that weekday's hours. There are at most 30, one per date,
each with at least one range. A date before today in the business time zone
(the time zone the request sets, else the stored one) is refused unless the
business already has it: the daily
[`business-deletePastScheduleDays`](../scheduled-jobs.md) job deletes past
ones, so until it runs the app may send yesterday's day back unchanged. The
extra working days reach appointments with `BusinessEvent.Updated`, like the
weekly hours and days off.

`clientDataRetentionMonths` is how long the business keeps a client who
stops visiting. The business sets it as the controller of its clients'
data, within 12 to 120 months (default 36, `null` keeps the stored value).
The [`business-deleteInactiveClients`](../scheduled-jobs.md) job deletes a
client row once its `last_activity_at` (latest booked visit, creation or
edit) is older than that, and announces it with `BusinessEvent.ClientDeleted`
like [Delete client](delete-client.md).

```mermaid
flowchart TD
    Start([PUT /api/business/id]) --> PathCheck{path id == body.id?}
    PathCheck -- No --> R400a([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> ScheduleGiven{body.schedule present?}
    ScheduleGiven -- Yes --> WorkHours{any active day with empty workingTime?}
    WorkHours -- Yes --> R422a([422 BUSINESS_ACTIVE_DAY_WITHOUT_WORK_HOURS 200019])
    WorkHours -- No --> EmptyRange{schedule.hasEmptyWorkHour - any range with from == to?}
    EmptyRange -- Yes --> R422e([422 BUSINESS_EMPTY_WORK_HOUR_RANGE 200042])
    EmptyRange -- No --> DayOffRange{any dayOff.start > end?}
    DayOffRange -- Yes --> R422b([422 BUSINESS_INVALID_DAY_OFF_RANGE 200020])
    DayOffRange -- No --> ExtraHours{schedule.hasExtraWorkDayWithoutHours?}
    ExtraHours -- Yes --> R422x1([422 BUSINESS_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS 200071])
    ExtraHours -- No --> ExtraDuplicate{schedule.hasDuplicateExtraWorkDay - two on one date?}
    ExtraDuplicate -- Yes --> R422x3([422 BUSINESS_DUPLICATE_EXTRA_WORK_DAY 200073])
    ExtraDuplicate -- No --> ExtraLimit{schedule.hasTooManyExtraWorkDays - more than 30?}
    ExtraLimit -- Yes --> R422x4([422 BUSINESS_EXTRA_WORK_DAYS_LIMIT_REACHED 200074])
    ExtraLimit -- No --> Retention{body.clientDataRetentionMonths present and outside 12..120?}
    ScheduleGiven -- No --> Retention
    Retention -- Yes --> R422r([422 BUSINESS_CLIENT_DATA_RETENTION_OUT_OF_RANGE 200041])
    Retention -- No --> Tx[[Begin transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness id EXCLUSIVE - FOR UPDATE, first statement of the transaction, gives currency and time zone]
    Lock --> Found{business found?}
    Found -- No --> R404nf([404 Error.NotFound])
    Found -- Yes --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller BUSINESS.update?}
    Perm -- No --> R404([404 Error.OperationNotAllowed])
    Perm -- Yes --> ExtraPast{schedule.extraWorkDatesBefore today in body.timeZone or the locked business's time zone not empty?}
    ExtraPast -- No --> CurrencySent{body.currencyCode present?}
    ExtraPast -- Yes --> Stored[BusinessDataSource.getBusinessById id]
    Stored --> StoredPast{every past date already among the stored extra working days?}
    StoredPast -- No --> R422x2([422 BUSINESS_EXTRA_WORK_DAY_IN_PAST 200072])
    StoredPast -- Yes --> CurrencySent
    CurrencySent -- No --> Truncate
    CurrencySent -- Yes --> SameCurrency{currencyCode == stored currency?}
    SameCurrency -- Yes --> Truncate
    SameCurrency -- No --> ValidCurrency{CurrencyValidator.isValid currencyCode?}
    ValidCurrency -- No --> R422c([422 BUSINESS_INVALID_CURRENCY 200035])
    ValidCurrency -- Yes --> StoredValid{CurrencyValidator.isValid stored currency?}
    StoredValid -- No --> Truncate
    StoredValid -- Yes --> HasServices{ServiceDataSource.hasServices id?}
    HasServices -- Yes --> R422d([422 BUSINESS_CURRENCY_LOCKED 200036])
    HasServices -- No --> Truncate
    Truncate[Truncate name/description/address/socials to max length]
    Truncate --> Update[BusinessDataSource.updateBusiness updatedModel updatedAt - replaces the schedule and sets schedule_set = true when body.schedule is present]
    Update --> ScheduleSent{body.schedule present?}
    ScheduleSent -- Yes --> Followers[EmployeeDataSource.replaceScheduleOfFollowers id, schedule - locks the followers, working days and hours of every WORKING_WEEK and FULL follower, days off and extra working days of FULL followers only]
    Followers --> Event
    ScheduleSent -- No --> Event[eventProducer.send BusinessEvent.Updated]
    Event --> R204([204 No Content])
```

**Consumed by:** `BusinessEvent.Updated` → [appointments: refresh the
cached business snapshot](../appointments/on-business-updated.md).
