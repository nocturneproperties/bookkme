# React to a new demo account

`AuthEvent.DemoAccountCreated` → `SeedDemoBusiness`

Produced by [Start a demo account](../authorization/demo-start.md). Business
creates the sample business the demo shows: owned by the demo user, with the
owner as its only employee, the business's default working week (Monday to
Friday, 9 to 17), two service groups with two services each, and ten detached
sample clients with `@example.com` emails. The event's `businessKind` picks the
services (`GENERAL` consultations and sessions, `BEAUTY`, `FITNESS`, `TUTORING`
or `HEALTH`), and the device language (EN, UK or PL) the names of the
business, groups, services and clients and the currency (EUR, UAH or PLN)
(`DemoBusinessSample`). The time zone is the one the device sent, UTC when
it is unknown. Like any business a demo account creates
([Create business](create-business.md)), it is marked `demo` and gets a random
`demo-` link. The event's `startedAt`, `expiresAt` and `businessKind` are stored
with it and returned as `Business.demoDetails` (`BusinessDemo`), so the app can
show how long the demo still runs. Sample employees other than the owner are left out, since an
employee needs a real account.

The kind `EMPTY` creates the same business without sample data: it is named
"My Business" in the device language and has no service groups, services or
clients. `BusinessEvent.DemoBusinessSeeded` is still sent, with empty id lists,
so appointments are turned on for it.

The handler may run more than once, so it locks the owner's `user_limits` row
first and seeds nothing when they already own a business. A demo user who
created a business before the event arrived only gets the missing demo details
stored on it; a redelivery changes nothing.
A demo user deleted in the meantime (the user service answers 404) is skipped.
The events of a demo arrive in no fixed order, so a user who [upgraded](../authorization/demo-upgrade.md)
before this event was handled (their profile no longer has a placeholder
email) gets the same sample business as a regular one: not marked `demo`
and without demo details or a `demo-` link, since the upgrade's flag clearing already ran.
No email, push or other outside effect happens here.

```mermaid
flowchart TD
    Start([AuthEvent.DemoAccountCreated userId startedAt expiresAt timeZoneId language businessKind]) --> Owner[UserClient.getUserById userId]
    Owner -- 404 --> Skip([Done - nothing to seed])
    Owner -- other failure --> Retry([Failure - retried through the DLT])
    Owner -- ok --> Tx[[Begin transaction]]
    Tx --> Lock[UserLimitsDataSource.lockForUser userId - first statement]
    Lock --> Owns{BusinessDataSource.countBusinessesOwnedBy userId > 0?}
    Owns -- Yes --> Details[BusinessDataSource.setMissingDemoDetails userId - only on their demo businesses with demo_expires_at NULL]
    Details --> Done([Commit - already seeded])
    Owns -- No --> Found[BusinessFounder.found - createBusiness sample name by kind and language, currency by language, time zone, demo = email still a placeholder, with demo_started_at, demo_expires_at and demo_kind; owner employee with FULL permissions; random demo- link]
    Found --> Services[ServiceDataSource.createServiceGroup x2, createService x4 - none for EMPTY]
    Services --> Employee[EmployeeDataSource.updateEmployee - the owner provides every sample service]
    Employee --> Clients[ClientDataSource.createDetachedClients - 10 sample clients, none for EMPTY]
    Clients --> Event[eventProducer.send BusinessEvent.DemoBusinessSeeded businessId ownerUserId employeeId serviceIds clientIds]
    Event --> Commit([Commit])
```

**Consumed by:** `BusinessEvent.DemoBusinessSeeded` → [appointments: seed the
sample bookings](../appointments/on-demo-business-seeded.md).
