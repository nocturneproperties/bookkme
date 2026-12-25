# Update client

`PATCH /api/business/{businessId}/clients/{id}` → `UpdateClient`

Non-null fields on the request are applied, all others are left
unchanged. Personal info (`name`, `lastName`, `phone`, `email`,
`telegramUsername`) can only be
changed for a `Detached` client — an `Integrated` client's personal info is
synced from its linked user profile (see `SyncUserProfile`), so any of
those fields present on the request for an `Integrated` client is
rejected; only its `description` and `suspended` can be edited either way. An email
already held by another client of the business, detached or integrated,
is rejected by the unique index on `(business_id, email)`; the violation
surfaces when the update is written at commit and is mapped to
`BUSINESS_CLIENT_EXISTS`. Re-sending the client's own email touches only
its own row, so it passes. Phones are not unique per business.

`telegramUsername` follows [Create client](create-client.md): trimmed,
stored without a leading `@`, checked with `TelegramUsernameValidator`. A
blank one removes the stored username, so the operation passes it on as an
empty string, which `updateClient` stores as none. An `Integrated` client
may re-send its own username (with or without the `@`), but any other
value, blank included, is a personal info change.

`suspended` = true sets the row's `suspended_at` to now, or keeps it when
the client is already suspended, and false clears it. While it is set, the
client can't book online at this business: their own booking requests are
refused with `BUSINESS_CLIENT_SUSPENDED` ([Get appointment booking
context](get-appointment-booking-context.md)). Staff can still book them,
and their pending requests and booked appointments stay. It is not personal
info, so it can be set on a detached and an integrated client alike and
announces nothing.

When the name, last name, phone or email actually changes, the row's
`details_updated_at` moves to now and `BusinessEvent.ClientUpdated` carries
the new details and that time to appointments, which updates every
appointment and request of the client (past ones included) unless it
already holds newer details. A change of only the description, Telegram
username or `suspended` keeps the stamp and publishes nothing. The client
row is locked first, before the permission lookup.

Every format check runs before the transaction, so an invalid body never
takes a connection and answers 422 even to a caller without access; the
`Integrated` check compares the already trimmed values with the stored row.

```mermaid
flowchart TD
    Start([PATCH /api/business/businessId/clients/id]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> IdCheck{path id == body id?}
    IdCheck -- No --> R400([400 Invalid request])
    IdCheck -- Yes --> NameCheck{name/lastName valid, if present?}
    NameCheck -- No --> R422a([422 BUSINESS_CLIENT_NAME_VALIDATION_ERROR 200005])
    NameCheck -- Yes --> PhoneCheck{phone valid, if present?}
    PhoneCheck -- No --> R422a
    PhoneCheck -- Yes --> EmailCheck{email valid, if present?}
    EmailCheck -- No --> R422a
    EmailCheck -- Yes --> TelegramCheck{telegramUsername absent, blank, or valid without its leading at sign?}
    TelegramCheck -- No --> R422t([422 BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID 200056])
    TelegramCheck -- Yes --> Tx[[Begin transaction]]
    Tx --> Lock[ClientDataSource.getClientForUpdate businessId id - FOR UPDATE]
    Lock --> Suspended{BusinessPermissionDataSource.getPermission - caller is a suspended employee of the business?}
    Suspended -- Yes --> R403s([403 BUSINESS_EMPLOYEE_ACCESS_SUSPENDED 200034])
    Suspended -- No --> Perm{caller CLIENTS.update?}
    Perm -- No --> R404a([404 Error.OperationNotAllowed])
    Perm -- Yes --> Found{client found?}
    Found -- No --> R404b([404 UpdateClient.Error.NotFound])
    Found -- Yes --> TypeCheck{client is Integrated and a personal field differs from the stored one?}
    TypeCheck -- Yes --> R422d([422 BUSINESS_CLIENT_PERSONAL_INFO_NOT_EDITABLE 200026])
    TypeCheck -- No --> Update[ClientDataSource.updateClient businessId model - suspended sets or clears suspended_at, kept when absent, empty telegramUsername clears it, details_updated_at = now when name, lastName, phone or email changed]
    Update -- email unique index violated --> R422b([422 BUSINESS_CLIENT_EXISTS 200004])
    Update --> Updated{row updated?}
    Updated -- No --> R404b
    Updated -- Yes --> Changed{details_updated_at moved?}
    Changed -- Yes --> Send["Send BusinessEvent.ClientUpdated businessId clientId userId details - outbox, sealed under the client's key"]
    Send --> R200([200 Updated ClientRemote])
    Changed -- No --> R200
```

**Consumed by:**
- `BusinessEvent.ClientUpdated` → [appointments: keep the client's snapshots current](../appointments/on-client-updated.md).
