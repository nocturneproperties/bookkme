# Create appointment request

`POST /api/appointments/request` → `CreateAppointmentRequest`

`BookingQuoteVerifier` validates the offer with `ValidationType.SERVICE_QUOTE`, fetching the business signing key by the token's `kid` from `/jwks.json`. In the monolith this endpoint publishes auth and business verification keys together, including retiring keys; standalone business publishes its own keys.

A [demo account](../authorization/demo-start.md) (the access token's `demo`
claim) can't make appointment requests at all, not even at its own sample
business: demo accounts exist only for trying BookkMe as a business, and only
real clients book. The request is refused with `APPOINTMENTS_DEMO_RESTRICTED`
before any transaction opens or the offer is used, since a demo takes one
anonymous tap to create and would otherwise let anyone flood real businesses
with requests from throwaway clients. Real clients may still book into a demo
business through its link. Staff bookings (`POST /api/appointments`,
`POST /api/appointments/instant`) already require a grant, so a demo account
can only make them at a business it belongs to.

A client submits an `AppointmentRequestDraft` carrying the signed
`offerToken` produced earlier by the business service's
`POST /api/service/quote` (`IssueServiceQuote`, read-only — not diagrammed
here) alongside only the requested slot and the ids of the employee and
services — no name, contact or pricing data travels from the client, and no
client id either: the caller never gets to assert whose client record a
booking attaches to, it is always the authenticated `userId`. Multiple
instances of the same service are requested explicitly, not by repeating an
id: `draft.services` is a `List<RequestedService>` (`serviceId` + `count`,
e.g. `RequestedService(serviceX, 5)` for 5 counts of service X), one entry
per distinct service — rejected up front, before the offer token is reserved
or a transaction opens, with 422 `SERVICE_SELECTION_INVALID` if the list is
empty, any entry's `count` is not positive, or the same `serviceId` appears
in more than one entry (a client must fold that into a single entry's
`count`, not send two entries for the same service). An offer older than its
10 minutes answers 422 `OFFER_EXPIRED`, so the app can fetch a new one; a
forged or mismatched one answers 400 `SERVICES_VALIDATION_FAILED`, and a
business without appointment settings 422 `APPOINTMENTS_NOT_ENABLED`. Once that shape is
validated, `draft.services` is already the distinct id + count map the rest
of the operation needs — no flattening — and it's compared directly against
the quote's claimed counts (`draft.services.associate { serviceId to count
}` vs. `claimedServiceCounts`). `IssueServiceQuote` still signs the *count
per distinct service id* into `QuoteClaims.CLAIM_SERVICES`
(`QuoteClaims.encodeServiceCounts` — `"<serviceId>:<count>"` entries) and
its own route still accepts a flat, possibly-repeated id list to derive
those counts from (unchanged, out of scope here) — only the draft's wire
shape is count-based. Once the signature and business id checks pass, the
employee, client and *distinct* services are resolved from the business
service in a single call to `GetAppointmentBookingContext`
(`BusinessClient.getAppointmentBookingContext`, given `businessId`,
`employeeId`, the caller's `userId` and the draft's distinct `serviceId`s —
one entry per service, not one per requested instance) — this is the
operation's actual authorization gate for *identity*: an employee that no
longer exists in the business, or a service that has since been removed,
fails here even if the signature check passed. The client side of that
resolution is a get-or-create keyed on `(businessId, userId)`
(`ClientDataSource.getClientByUserId`, falling back to
`ClientDataSource.getOrCreateIntegratedClient` seeded from the caller's
profile via `UserClient.getUserById` on the very first booking with this
business) inside the same call — so a first-time client is provisioned
without appointments ever needing to know or store a client id itself, and
without a second round trip to business. A client the business suspended is
refused there with `BUSINESS_CLIENT_SUSPENDED`, before automatic approval is
even looked at. Only once that context is
resolved does the operation expand it back into one `Service` per requested
instance itself, matching each resolved distinct service against its
`RequestedService.count` (`context.services.associateBy { it.id }`, then
`draft.services.flatMap { List(count) { resolvedService } }`) — business
never sees or returns a repeated-by-count list, appointments is the only
side that needs individual instances, to build one `ServiceSnapshot` per
instance. The full `AppointmentRequest` (with real `EmployeeSnapshot`,
`ClientSnapshot`, one `ServiceSnapshot` per instance) is then built and its
total price *and* total duration compared against the token's frozen
values — the quote signs both
(`QuoteClaims.CLAIM_TOTAL`, `CLAIM_DURATION`), so a service whose duration
changes after the quote was issued (even if its price didn't) is caught the
same way a price change is, instead of silently booking a
longer-or-shorter slot than the client agreed to. There is no business-permission check on
top of this, since the caller is the client booking with the business, not
a staff member. If the business has `automaticApproval` on, the request is
approved immediately by delegating into [Create appointment from a pending
request](create-appointment-from-request.md)'s shared verify/persist logic
instead of being stored as pending. The `offerToken` is reserved up front
with one atomic `CacheClient.setIfAbsent` (Redis `SET NX EX`, 10 minutes, the
same as the quote's own TTL), so two concurrent requests carrying the same
token cannot both get past it: the loser gets `TOKEN_ALREADY_USED` and does
not touch the winner's reservation. A cache outage at this step fails the
request rather than booking without replay protection. On success the
reservation is simply kept. On **any** failure after the reservation, every
error node below the reservation, an unexpected error, or the call being
cancelled, the token is released again (`releaseOfferToken`, run
`NonCancellable`, best effort), so a rejected request does not burn the
client's quote. If that release itself fails it is only logged and the
original error is returned; the token then stays unusable until it expires
and the client has to request a new quote.

A booking from an account whose deletion appointments has already handled
is rejected: it would otherwise store the deleted person's details after
the erasure ran. The check reads `deleted_user` with a shared lock as the
transaction's first statement, so a deletion running at the same moment
either finishes first (and the booking is rejected) or waits for the
booking to commit and then erases it by `client_user_id`.

A booking for a client the business has deleted is rejected the same way
(the client id from the booking context, checked in `deleted_client` with a shared lock right after the
account): the business may have deleted the client after handing out its
details and before the booking reached appointments. A client deletion
running at the same moment either finishes first or waits for the booking
and then erases it by `client_id`.

A user holds at most a fixed number of pending requests at one business
(`AppointmentSettings.maxPendingRequestsPerClient`: 10, or the value an
operator stored in `appointment_settings.max_pending_requests_per_client`).
The count runs after the settings row lock, so concurrent requests by the same
user can't both take the last slot. Only requests waiting for approval count;
a business that approves automatically books straight away and isn't limited.
The limit is checked after the date, schedule and overlap checks, so a request
that is wrong anyway reports that error. The client frees a place by
withdrawing a request ([Withdraw appointment
request](withdraw-appointment-request.md)).

Every request gets a seven-digit booking reference (1000000 to 9999999), drawn at random
after the settings lock so that no appointment or request of the business has it, as
described in [Create instant appointment](create-appointment-instant.md). It is drawn
before `automaticApproval`, so an automatically approved booking keeps it as the
appointment's reference, and an approved request passes it to its appointment.

A business can pause online booking (`AppointmentSettings.onlineBookingPaused`,
set through [Edit appointment settings](edit-appointment-settings.md)). While it
is paused every booking request answers 422 `ONLINE_BOOKING_PAUSED`, checked
right after the settings row lock and before `automaticApproval`, so a business
that approves automatically books nothing either. `POST /api/appointments/slots`
answers the same code, and `GET /api/appointments/booking-info/{businessId}`
carries the flag so the app can say so before the client picks services. Staff
bookings, edits and approvals don't read it, requests sent before the pause stay
pending, and clients can still withdraw them.

Clients can book only so far ahead (`AppointmentSettings.maxBookingDaysAhead`,
1 to 730 days, 730 unless the business lowers it), so nobody can fill the
database with requests for distant dates. The last
bookable date is today in the business time zone plus that many days, and an
appointment may start any time on it. A request starting later answers 422
`BOOKING_TOO_FAR_AHEAD`, checked right after the pause and before
`automaticApproval`. `POST /api/appointments/slots` still accepts any valid
range but returns the later days empty, and
`GET /api/appointments/booking-info/{businessId}` carries the limit. Staff
bookings, edits and approvals ignore it, and requests already sent for a date
past a newly lowered limit stay pending.

A business can ask for some notice before an online booking
(`AppointmentSettings.minBookingNoticeMinutes`, 0 to 10080 minutes, 0 unless the
business raises it). It is counted in exact minutes from now, not in days or
working hours, and a start exactly that far away is still accepted. A request
starting sooner answers 422 `BOOKING_TOO_SOON`, checked right after the limit
above and before `automaticApproval`; a start already in the past keeps
answering `DATE_IN_PAST`. `POST /api/appointments/slots` leaves those starts out,
and `GET /api/appointments/booking-info/{businessId}` carries the notice. A slot
can fall inside the notice while the client is still filling in the booking, so
the app offers other times on `BOOKING_TOO_SOON`. Staff bookings, edits and
approvals ignore it, and requests already sent stay pending when the notice is
raised or their start comes closer than it.

The employee can hold only one appointment at a time. `EmployeeBookings.requireFree` reads the employee's `SCHEDULED` appointments in the business, whoever booked them, around the slot widened by `inBetweenBreakInMinutes` on both sides, and rejects the booking with 422 `EMPLOYEE_BUSY` (300032) when one other than the booking itself is found. It runs after the settings lock, which serializes every booking of the business, so two bookings can't both take the same employee's time. Pending requests don't block anyone: several clients may request the same time, and once staff approve one, approving another answers `EMPLOYEE_BUSY`. The client's own other bookings are not checked: a client may take two services with two employees at once. `POST /api/appointments/slots` offers only starts that pass the same check.

This route answers `EMPLOYEE_BUSY`, `BUSINESS_TIME_NOT_ALLOWED` and `EMPLOYEE_TIME_NOT_ALLOWED` with a
`BookingServerError`, like the staff routes: the times of the bookings in the way (times only, nothing else about
them), the break, or that date's working hours (see [Create appointment from a pending
request](create-appointment-from-request.md)).

```mermaid
flowchart TD
    Start([POST /api/appointments/request]) --> Auth{JWT valid?}
    Auth -- No --> R401([401 Unauthorized])
    Auth -- Yes --> Demo{AppPrincipal.isDemo?}
    Demo -- Yes --> R422demo([422 APPOINTMENTS_DEMO_RESTRICTED 300035 - no transaction, offer token untouched])
    Demo -- No --> Selection{"draft.services not empty, every count > 0, no duplicate serviceId?"}
    Selection -- No --> R422i([422 SERVICE_SELECTION_INVALID 300024 - no transaction, offer token untouched])
    Selection -- Yes --> Reserve{requestDataSource.reserveOfferToken offerToken - atomic SET NX EX 10m}
    Reserve -- already reserved --> R422a([422 QUOTE_TOKEN_ALREADY_USED 300016 - reservation left untouched])
    Reserve -- reserved --> Verify[Verify offerToken signature - SERVICE_QUOTE - business key from /jwks.json by kid]
    Verify -- invalid signature or claims --> R400s([400 SERVICES_VALIDATION_FAILED 300014])
    Verify -- valid signature, expired --> R422exp([422 OFFER_EXPIRED 300040])
    Verify -- valid --> ServicesCheck{draft.services per-id counts and businessId match token claims?}
    ServicesCheck -- No --> R400b([400 SERVICES_VALIDATION_FAILED 300014])
    ServicesCheck -- Yes --> Resolve[[BusinessClient.getAppointmentBookingContext businessId employeeId userId distinct serviceIds]]
    Resolve --> EmptyListCheck{serviceIds empty?}
    EmptyListCheck -- Yes --> R422h([422 BUSINESS_QUOTE_EMPTY_SERVICE_LIST 200014 - unreachable here, Selection already rejects an empty list])
    EmptyListCheck -- No --> EmployeeLookup[EmployeeDataSource.getEmployee businessId employeeId]
    EmployeeLookup -- missing --> R404b([404 BUSINESS_EMPLOYEE_NOT_EXISTS 200024])
    EmployeeLookup -- found --> SuspendedCheck{employee.isSuspended?}
    SuspendedCheck -- Yes --> R422s([422 BUSINESS_EMPLOYEE_SUSPENDED 200033 - see business/set-employee-suspension.md])
    SuspendedCheck -- No --> LeavingCheck{employee.isLeaving - account deletion scheduled?}
    LeavingCheck -- Yes --> R422lv([422 BUSINESS_EMPLOYEE_LEAVING 200062 - any date, see business/on-account-deletion-scheduled.md])
    LeavingCheck -- No --> ClientLookup{ClientDataSource.getClientByUserId businessId userId}
    ClientLookup -- none yet --> ClientCreate[UserClient.getUserById userId then ClientDataSource.getOrCreateIntegratedClient]
    ClientLookup -- found --> ClientSuspended
    ClientCreate --> ClientSuspended{client.isSuspended?}
    ClientSuspended -- Yes --> R422cs([422 BUSINESS_CLIENT_SUSPENDED 200079 - see business/update-client.md])
    ClientSuspended -- No --> ServicesResolve[ServiceDataSource.getServicesByIds distinct serviceIds]
    ServicesResolve -- service missing --> R422g([422 BUSINESS_QUOTE_SERVICE_NOT_FOUND 200013])
    ServicesResolve -- resolved --> Expand[Expand each resolved service by its RequestedService.count]
    Expand --> BuildRequest[Build AppointmentRequest from resolved employee/client and expanded services - RequestClientSnapshot.userId = userId, the caller]
    BuildRequest --> PriceCheck{request.totalAmount == token.total?}
    PriceCheck -- No --> R400a([400 PRICE_CHANGED 300013])
    PriceCheck -- Yes --> DurationCheck{request.dateEnd - request.date == token.duration?}
    DurationCheck -- No --> R400c([400 DURATION_CHANGED 300017])
    DurationCheck -- Yes --> Tx[[Begin transaction]]
    Tx --> Deleted["DeletedUserDataSource.isDeletedForShare userId - LOCK IN SHARE MODE, first statement"]
    Deleted -- deleted --> R404del([404 Error.OperationNotAllowed - the account was deleted])
    Deleted -- not deleted --> ClientDeleted["DeletedClientDataSource.isDeletedForShare businessId request.client.id - LOCK IN SHARE MODE"]
    ClientDeleted -- deleted --> R404client([404 Error.OperationNotAllowed - the business deleted the client])
    ClientDeleted -- not deleted --> Settings[AppointmentSettingsDataSource.getForUpdate businessId]
    Settings -- not found --> R422off([422 APPOINTMENTS_NOT_ENABLED 300030])
    Settings -- found --> Paused{settings.onlineBookingPaused?}
    Paused -- Yes --> R422paused([422 ONLINE_BOOKING_PAUSED 300043])
    Paused -- No --> Window{"request.date on or before today + maxBookingDaysAhead?"}
    Window -- No --> R422far([422 BOOKING_TOO_FAR_AHEAD 300044])
    Window -- Yes --> Notice{"request.date from now until now + minBookingNoticeMinutes, end exclusive?"}
    Notice -- Yes --> R422soon([422 BOOKING_TOO_SOON 300046])
    Notice -- No --> Reference["BookingReferences.draw businessId - random seven-digit reference no appointment or request of the business has, after the settings lock"]
    Reference --> AutoApproval{settings.automaticApproval?}
    AutoApproval -- Yes --> Delegate[CreateAppointment.createBypassingPermissions request context.employee.schedule - request.createdAt = clock now becomes requestedAt]
    Delegate --> DelegateFlow[[See create-appointment-from-request.md verify and persist flow]]
    DelegateFlow --> Commit
    AutoApproval -- No --> PastCheck{request.date < now?}
    PastCheck -- Yes --> R422c([422 DATE_IN_PAST 300012])
    PastCheck -- No --> BizDay{settings.requireBookable - business works on date, or inside its range running past midnight?}
    BizDay -- No --> R422bd([422 BUSINESS_DATE_NOT_ALLOWED 300003])
    BizDay -- Yes --> BizTime{business ranges cover date to dateEnd, past midnight joined?}
    BizTime -- No --> R422bt([422 BUSINESS_TIME_NOT_ALLOWED 300002])
    BizTime -- Yes --> EmpDay{context.employee.schedule works on date, or inside its range running past midnight?}
    EmpDay -- No --> R422ed([422 EMPLOYEE_DATE_NOT_ALLOWED 300027])
    EmpDay -- Yes --> EmpTime{context.employee.schedule ranges cover date to dateEnd?}
    EmpTime -- No --> R422et([422 EMPLOYEE_TIME_NOT_ALLOWED 300028])
    EmpTime -- Yes --> EmployeeBusy{"EmployeeBookings.requireFree - AppointmentDataSource.getEmployeeBookings businessId employee.id date - break until dateEnd + break: any SCHEDULED appointment of the employee, whoever booked it, other than this booking?"}
    EmployeeBusy -- Yes --> R422busy([422 EMPLOYEE_BUSY 300032])
    EmployeeBusy -- No --> Pending{AppointmentRequestDataSource.countPendingByUser userId businessId >= settings.maxPendingRequestsPerClient?}
    Pending -- Yes --> R422p([422 PENDING_REQUESTS_LIMIT_REACHED 300029])
    Pending -- No --> Create[AppointmentRequestDataSource.create request - createdAt = now, with the drawn reference]
    Create --> Snapshot[AppointmentSubscriptionDataSource.getBusinessSnapshot businessId]
    Snapshot -- missing --> R404d([404 Error.NotFound - logged as data inconsistency])
    Snapshot -- found --> Visit[eventProducer.send AppointmentEvent.ClientVisitBooked businessId client.id dateEnd]
    Visit --> Event["eventProducer.send AppointmentEvent.RequestCreated - clientUserId = request.client.userId, employeeUserId, date, price, requestId, businessId, serviceNames one per booked unit; no names, so stored unencrypted"]
    Event --> Commit[[Commit transaction]]
    Commit --> R204([204 No Content - offerToken stays reserved])
```

**Consumed by:** `AppointmentEvent.RequestCreated` → [notifications: notify the
employee](../notifications/on-appointment-request-created.md);
`AppointmentEvent.ClientVisitBooked` → [business: record the client's
visit](../business/on-client-visit-booked.md). The
`automaticApproval` branch delegates into [Create appointment from a
pending request](create-appointment-from-request.md)'s shared logic and
sends `AppointmentEvent.RequestApproved` instead — see [notifications:
notify the client of
approval](../notifications/on-appointment-request-approved.md).
