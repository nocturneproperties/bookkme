# Import clients

`POST /api/business/{businessId}/clients/import` → `ImportClients`

Batch version of [Create client](create-client.md) for importing contacts,
e.g. from the phone book: up to `ImportClients.MAX_CLIENTS` (500) detached
clients per request, so a larger phone book is sent in several requests.
The body carries no `userId`, so an import can never create an integrated
client. Every entry goes through the same field validation as a single
create (`Client.validatedFields()`); instead of failing the request, an
invalid entry is skipped and reported in `rejected` with its position in
the request and the error code a single create would have returned. Valid
entries are created in one batch insert, all in one transaction. The size
limit and the per-entry validation run before the transaction, so a too
large import never takes a connection; an entry with an invalid
`telegramUsername` is rejected with `BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID`.

An email is unique per business across every client, detached or
integrated (`client_business_id_email_unique`), so an entry whose email
already belongs to a client of the business, or to an earlier entry of
the same import, is rejected with `BUSINESS_CLIENT_EXISTS`. Emails are
compared ignoring case, like the index's collation. Phones are not unique,
so a shared phone is never a reason to reject. Existing clients are read
with one `getClientsByEmails` query for every email of the import. A concurrent write that takes one of those values between that
read and the insert fails the insert on the unique index, which rolls the
whole import back as `BUSINESS_CLIENT_EXISTS`; retrying it reports that
entry as rejected.

```mermaid
flowchart TD
    Start([POST /api/business/businessId/clients/import]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Size{more than 500 clients?}
    Size -- Yes --> R422s([422 BUSINESS_CLIENT_IMPORT_TOO_LARGE 200039])
    Size -- No --> Validate[validatedFields per entry - invalid entry goes to rejected with 200005, 200025 or 200056]
    Validate --> Tx[[Begin transaction]]
    Tx --> Lock[BusinessDataSource.lockBusiness businessId EXCLUSIVE - first statement, gives LockedBusiness.limits]
    Lock -- not found --> R404nf([404 Error.NotFound])
    Lock -- locked --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller CLIENTS.update?}
    Perm -- No --> R404a([404 Error.OperationNotAllowed])
    Perm -- Yes --> Lookup[ClientDataSource.getClientsByEmails businessId emails]
    Lookup --> Dedup[entry whose email is taken by an existing client or an earlier entry goes to rejected with 200004]
    Dedup --> Slots[free slots = limits.maxClients - ClientDataSource.countClients businessId]
    Slots --> OverLimit[entries past the free slots go to rejected with BUSINESS_CLIENTS_LIMIT_REACHED 200046, in request order]
    OverLimit --> Any{any entry accepted?}
    Any -- No --> R200([200 ClientImportResult created and rejected])
    Any -- Yes --> Insert[ClientDataSource.createDetachedClients businessId accepted]
    Insert -- unique index violated by a concurrent write --> R422e([422 BUSINESS_CLIENT_EXISTS 200004])
    Insert -- ok --> R200
```
