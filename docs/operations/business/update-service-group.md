# Rename service group

`PUT /api/business/{businessId}/service_group/{id}` → `UpdateServiceGroup`

The body is the `ServiceGroup` the client already holds with a new `name`.
Only the name is taken from it: the row is found by the path id inside the
business the permission check ran against (`WHERE id = ? AND business_id =
?`), `business_id` is never written, and the response carries the stored
group, so its `createdAt` is the server's and not the one sent. A group id of
another business matches nothing and answers 404, exactly like an unknown id.

The group keeps its id, so its services stay in it and need no update.
Appointments, requests and price adjustments already booked keep the group
name they were booked under (`ServiceSnapshot.groupName`); only new bookings
get the new name.

The operation first takes `lockBusiness(businessId, RowLock.EXCLUSIVE)`, like
[`CreateServiceGroup`](create-service-group.md) and
[`DeleteServiceGroup`](delete-service-group.md), so group writes of one
business run one after another and the locking read of the group row never
meets a row changed after the transaction's snapshot. Two groups of a business
cannot share a name: the unique index on `(business_id, name)` rejects the
write and the operation answers `BUSINESS_SERVICE_GROUP_EXISTS`. Saving a
group under the name it already has succeeds.

```mermaid
flowchart TD
    Start([PUT /api/business/businessId/service_group/id]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> PathCheck{path businessId == body.businessId and path id == body.id?}
    PathCheck -- No --> R400([400 Bad Request])
    PathCheck -- Yes --> NameCheck{group.name blank or longer than 512 characters?}
    NameCheck -- Yes --> R422a([422 BUSINESS_SERVICE_GROUP_VALIDATION_ERROR 200011])
    NameCheck -- No --> Tx[[Begin transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness businessId EXCLUSIVE - FOR UPDATE, first statement of the transaction]
    Lock -- not found --> R404nf([404 Error.NotFound])
    Lock -- locked --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller SERVICES.update?}
    Perm -- No --> R404([404 Error.OperationNotAllowed])
    Perm -- Yes --> Rename[ServiceDataSource.editServiceGroup group - sets name and updatedAt on the row with this id in this business]
    Rename -- no such group in the business --> R404g([404 Error.NotFound])
    Rename --> Constraint{Unique constraint violated - another group of the business has the name?}
    Constraint -- Yes --> R422b([422 BUSINESS_SERVICE_GROUP_EXISTS 200010])
    Constraint -- No --> R200([200 Stored ServiceGroup])
```
