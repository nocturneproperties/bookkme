# Update service

`PUT /api/business/{businessId}/service/{id}` → `UpdateService`

The price is always stored in the business currency: the amount from the
body is kept and its currency is replaced by `business.currency`, so every
service of a business shares one currency and quote/appointment totals can be
summed. An amount the business currency cannot represent (`100.50` for a `JPY`
business) is rejected rather than rounded; trailing zeros (`100.00` → `JPY
100`) are fine. The business row is locked with `RowLock.SHARED` (`LOCK IN
SHARE MODE`): service writes do not block each other, but a currency change in
[`UpdateBusiness`](update-business.md) (`RowLock.EXCLUSIVE`) waits for them,
and they wait for it. A stored currency that is not a supported currency
(legacy data such as `usd`) is rejected until the business currency is fixed.

The group is resolved server-side with `getServiceGroup(group.id,
businessId)`: a group of another business is rejected, and the stored group
replaces whatever group object the client sent, in both the row and the
response. [`DeleteServiceGroup`](delete-service-group.md) takes the business
lock exclusively, so the group cannot disappear between the check and the
write.

Lock first: the business row lock is the transaction's first statement,
before the permission lookup. InnoDB fixes a REPEATABLE READ snapshot at the
first plain read, so taking the lock first makes every later plain read see
whatever the previous lock holder committed; locking after a plain read would
leave the checks on a stale snapshot (`BusinessRowLockMariaDbTest`).

`editService` matches the row by both its id and the business id the
permission check ran against, so a caller allowed to edit one business's
services cannot rewrite another business's service by id; it also persists
`name`, so a rename that collides with an existing service name now reaches
the unique-constraint branch.

The optional `employees` list (body field 9) sets exactly who provides the
service; without it the current links are kept and nothing below runs. More
than 500 distinct ids is refused before the transaction. After the edit, the
current providers are read with `getServiceEmployeeIds(businessId, id)` and
compared with the list: nothing changed means no further reads or writes, so
sending the same list twice is harmless. Otherwise the caller needs
`EMPLOYEES` update; when the only employee added or removed is the caller,
`EMPLOYEES` view is enough (`assertOrSelf` with the set of employees).
Added ids must be employees of the business (suspended ones allowed); they
are linked with `assignService` and the dropped ones unlinked with
`unassignService`, both scoped to the business. An empty list takes the
service from everyone.

```mermaid
flowchart TD
    Start([PUT /api/business/businessId/service/id]) --> PathCheck{path businessId == body.businessId and path id == body.id?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> NameCheck{service.name blank?}
    NameCheck -- Yes --> R422a([422 BUSINESS_SERVICE_NAME_VALIDATION_ERROR 200008])
    NameCheck -- No --> TooMany{more than 500 distinct employee ids?}
    TooMany -- Yes --> R422t([422 BUSINESS_SERVICE_EMPLOYEES_TOO_MANY 200058])
    TooMany -- No --> Tx[[Begin transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness businessId SHARED - LOCK IN SHARE MODE, first statement of the transaction]
    Lock --> Found{business found?}
    Found -- No --> R404nf([404 Error.NotFound])
    Found -- Yes --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller SERVICES.update?}
    Perm -- No --> R404([404 Error.OperationNotAllowed])
    Perm -- Yes --> Supported{CurrencyValidator.isValid business currency?}
    Supported -- No --> R422d([422 BUSINESS_SERVICE_BUSINESS_CURRENCY_INVALID 200038])
    Supported -- Yes --> Price{price amount fits the business currency's decimal places?}
    Price -- No --> R422c([422 BUSINESS_SERVICE_PRICE_PRECISION_INVALID 200037])
    Price -- Yes --> Group[ServiceDataSource.getServiceGroup group.id businessId - scoped to the business]
    Group --> GroupFound{group belongs to the business?}
    GroupFound -- No --> R422e([422 BUSINESS_SERVICE_GROUP_NOT_EXISTS 200012])
    GroupFound -- Yes --> Edit[ServiceDataSource.editService service with the stored group and the price re-denominated in the business currency]
    Edit --> Scoped{row matched WHERE id = service.id AND business_id = service.businessId?}
    Scoped -- No --> R404nf
    Scoped -- Yes --> HasEmployees{employees list sent?}
    HasEmployees -- No --> Constraint
    HasEmployees -- Yes --> Current[EmployeeDataSource.getServiceEmployeeIds businessId id]
    Current --> Changed{added or removed employees?}
    Changed -- No --> Constraint
    Changed -- Yes --> EmpPerm{caller EMPLOYEES.update?}
    EmpPerm -- Yes --> Exist
    EmpPerm -- No --> Self{EMPLOYEES.view and only the caller's own employee added or removed?}
    Self -- No --> R404
    Self -- Yes --> Exist{EmployeeDataSource.getExistingEmployeeIds - every added id an employee of the business?}
    Exist -- No --> R422n([422 BUSINESS_SERVICE_EMPLOYEE_NOT_EXISTS 200059])
    Exist -- Yes --> Links[EmployeeDataSource.assignService added, unassignService removed]
    Links --> Constraint{Unique constraint violated - name exists?}
    Constraint -- Yes --> R422b([422 BUSINESS_SERVICE_EXISTS 200007])
    Constraint -- No --> R200([200 Updated Service])
```
