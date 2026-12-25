# Get appointment booking context (internal)

`POST /api/internal/business/{id}/appointment-booking-context` → `GetAppointmentBookingContext`

Called by appointments when a user books, to resolve the employee, the
services and the user's client record from the business service's own
data. An employee booking an existing client uses [Get staff booking
context](get-staff-booking-context.md) instead. On the user's first booking with the business it attaches them as an
integrated client. A detached client is only a placeholder for a person
until they use the app, so before inserting a new row it looks for the
detached client of the business holding the user's email
(`getClientsByEmails`; the email is unique per business, so there is at
most one) and takes it over instead: the row keeps its `id` (which
appointments store as `client_id`) and `description`, gets the user's
`user_id`, and its name, last name, email and phone are replaced by the
profile's (the stored phone is kept when the profile has none), with
`details_updated_at` = now when they changed. One
`BusinessEvent.ClientLinked` with no merged ids then names the row, its
new owner and its new details, so appointments records the account on its
history and replaces the detached name, phone and email on it. Integrated
rows of other users are never taken over.

The context carries the client's `details_updated_at`
(`clientDetailsUpdatedAt`, field 4), which the booking stores with the
client snapshot, so a `ClientUpdated` older than the booked details is
never applied over them.

A client the business suspended (`client.suspended_at` set) is refused with 422
`BUSINESS_CLIENT_SUSPENDED`, whatever the business's approval setting. The
check runs on the resolved row, so a person who signs up with the email of a
suspended detached client is refused too; the takeover rolls back with the
transaction and the row stays detached and suspended. Staff bookings ([Get
staff booking context](get-staff-booking-context.md)) don't check it.

Only the email is matched, because only the email is verified: sign-up
proves the address with a code, so the takeover goes to the person who
owns it. A phone is never verified and is not unique per business, so a
detached row holding only the user's phone stays as it is and the user gets
a new row.

```mermaid
flowchart TD
    Start([POST /api/internal/business/id/appointment-booking-context]) --> Empty{serviceIds empty?}
    Empty -- Yes --> R422e([422 BUSINESS_QUOTE_EMPTY_SERVICE_LIST 200014])
    Empty -- No --> Tx[[Begin transaction]]
    Tx --> Emp[EmployeeDataSource.getEmployee businessId employeeId]
    Emp -- not found --> R404([404 BUSINESS_EMPLOYEE_NOT_EXISTS 200024])
    Emp -- suspended --> R422s([422 BUSINESS_EMPLOYEE_SUSPENDED 200033])
    Emp -- leavesAt set, account deletion scheduled --> R422l([422 BUSINESS_EMPLOYEE_LEAVING 200062 - any date])
    Emp -- ok --> Own[ClientDataSource.getClientByUserId businessId userId]
    Own -- found --> ClientSuspended
    Own -- none --> Profile[UserClient.getUserById userId - name, email, phone, telegramUsername]
    Profile --> Match[ClientDataSource.getClientsByEmails businessId email - detached only]
    Match -- none --> Create[ClientDataSource.getOrCreateIntegratedClient businessId profile]
    Match -- found --> TakeOver[ClientDataSource.takeOverClient businessId detached.id profile]
    TakeOver -- ok --> Linked["eventProducer.send BusinessEvent.ClientLinked businessId detached.id userId details mergedClientIds = empty"]
    TakeOver -- taken over concurrently --> Create
    Linked --> ClientSuspended
    Create --> ClientSuspended{client.isSuspended?}
    ClientSuspended -- Yes --> R422c([422 BUSINESS_CLIENT_SUSPENDED 200079 - rolled back, no takeover or new client])
    ClientSuspended -- No --> Services[ServiceDataSource.getServicesByIds - expanded per requested count]
    Services -- missing --> R422n([422 BUSINESS_QUOTE_SERVICE_NOT_FOUND 200013])
    Services -- ok --> R200([200 AppointmentBookingContext - with clientDetailsUpdatedAt])
```

**Consumed by:** `BusinessEvent.ClientLinked` → [appointments: give the client's appointments the account](../appointments/on-client-linked.md).
