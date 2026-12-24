# React to user deletion

Kafka topic `AuthEvent.UserDeleted` → `AppointmentEventHandler` → `DeleteUserAppointmentData`

Produced by [Delete account](../authorization/delete-account.md), the [`auth-handleDormantAccounts` job](../scheduled-jobs.md), the compensation of a failed [Verify sign-up](../authorization/sign-up.md) or [Sign in with Telegram](../authorization/telegram-sign-in.md) and, after a backup restore, the [`auth-reapplyErasures` job](../scheduled-jobs.md). Strips
this user's appointment footprint in every role, in one transaction:

- **As the client** (`client_user_id`, the client's own account recorded
  at booking): their upcoming scheduled appointments are cancelled with the
  reason "User deleted their account", freeing the slots, and the employee
  of each one is told through `AppointmentEvent.CancelledForDeletedClient`
  (no client name or address: it is sent after the erasure), unless that
  employee is the deleted user themselves, booked at their own business. Every one of
  their appointments then has its encrypted client name, phone, email,
  note and client note, the name's blind index `client_name_index` and
  `client_user_id` set to NULL, and the rows, their `client_id` and the
  scheduling history stay for the business.
- **As the employee** (`employee_user_id`, indexed): in a business they
  don't own, their upcoming scheduled appointments stay scheduled. Nothing
  is cancelled and the client is not told; `employee_removed_at` is set on
  each, which keeps it out of automatic completion and of employee reminders
  and day summaries (a client reminder still goes), until another employee
  takes it (any update that changes the employee clears it). Staff complete,
  mark or cancel it by hand, or it becomes `UNRESOLVED` 7 days after its
  end like any unanswered appointment. In a business they own (dropped
  below), the appointments are cancelled with the reason "Employee deleted
  their account" and a client with an account is told through
  `AppointmentEvent.Cancelled`, because the business and everything in it
  is gone. The appointments they
  worked are not rewritten: shredding their key makes the employee name
  unreadable, so the employee reads with an empty name and `erased` set, and `employee_user_id` keeps
  an id that no longer belongs to any account. Appointments erased before
  0.21.0 hold the nil UUID and no name instead, and read the same. An appointment they
  booked with themselves is cancelled with the client reason and notifies
  nobody.
- **As the initiator** (`initiator_user_id`, who booked): appointments
  they booked for someone else keep the booking but get the nil UUID as
  initiator.
- **Requests** where they are the client are deleted, and so are answered
  requests assigned to them. Pending requests assigned to them for another
  client stay pending with `employee_removed_at` set, waiting for another
  employee; one nobody answers expires as usual. Requests they only booked
  for someone else get the nil UUID as initiator.
- **Who is told**: for each business they don't own that keeps
  appointments or requests of theirs, the owner and every user with a
  non-suspended appointments update grant (read before the grants are
  deleted), minus the deleted user, each get one
  `AppointmentEvent.LeftWithoutEmployee` with the business, the old employee
  id and how many appointments and requests have no employee now. It holds
  no name, since it is sent by the erasure.
  Their permission grants are deleted, and so is their list of saved
  businesses (`saved_business`).
- **As the owner** (`business_has_appointments.owner_user_id`, indexed):
  every business they own is dropped with the other writes (the
  notifications above read their business snapshots before any write),
  and its appointments, requests,
  settings, working hours, days off and grants go with it by
  `ON DELETE CASCADE`. Appointments doesn't wait for
  `BusinessEvent.Deleted` for this; [React to business
  deletion](on-business-deleted.md) still runs and usually finds nothing.

The operation runs in phases: select, delete, notify, shred. Since one user can be both a client and
someone's employee or owner, the delete and notify phases each run the client side first (`deleteClientData`,
`notifyClientErasure`), then the business side (`deleteBusinessData`, `notifyBusinessErasure`); the select phase
locks the client rows, then the business rows, because every lock must come before the first plain read. Recording the
user in `deleted_user` comes first. Then every locking read
(`SELECT … FOR UPDATE`): the upcoming appointments in both roles in one
statement, `client_user_id = ? OR employee_user_id = ?`, answered by an
index merge of the two indexes; the client ids of their appointments and
requests; their own pending requests with another employee; the pending
requests assigned to them for another client; the businesses they own and
the client ids under them. Only then
come the plain reads, the upcoming appointments with their services, the
business snapshots for the notifications and the users allowed to update
appointments there, then the writes, the notifications and the shred. A locking read after the first plain read
would meet rows changed since that snapshot and fail with error 1020.

Erasing by `client_user_id` finds every row only if that column is
complete. Appointments booked for a client without an account get it later:
when business gives the row an account, [React to a client getting an
account](on-client-linked.md) fills it in. That event can arrive after this one, so it checks
`deleted_user` and erases the rows it links instead. Bookings check it too
and reject a deleted account. The record holds only the user id and the
time of the first deletion: it is inserted once and never updated, so a
repeated erasure (a link for an account already gone) neither changes it
nor takes an exclusive lock on it.

```mermaid
flowchart TD
    Start([Consume AuthEvent.UserDeleted]) --> Claim{"IdempotentDelivery.claim event:appointments:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Tx[[Begin transaction]]
    Tx --> Mark["DeletedUserDataSource.markDeleted userId - INSERT IGNORE into deleted_user"]
    Mark --> Upcoming["AppointmentDataSource.getUpcomingIdsOfUserForUpdate userId now - SELECT id FOR UPDATE by client_user_id OR employee_user_id, SCHEDULED, date_start after now"]
    Upcoming --> ClientIds["AppointmentDataSource and AppointmentRequestDataSource.getClientIdsOfUserForUpdate userId - SELECT client_id FOR UPDATE where client_user_id matches"]
    ClientIds --> Pending["AppointmentRequestDataSource.getPendingOfClientUserForUpdate userId - SELECT id, employee_user_id FOR UPDATE, PENDING, client_user_id matches and employee_user_id does not"]
    Pending --> Assigned["AppointmentRequestDataSource.getPendingAssignedToUserForUpdate userId - SELECT id, business_id, employee_id FOR UPDATE, PENDING, employee_user_id matches and client_user_id does not"]
    Assigned --> OwnedIds["AppointmentSubscriptionDataSource.getBusinessIdsOwnedByForUpdate userId, then getClientIdsForUpdate those businesses - SELECT FOR UPDATE the owned business ids and the client ids of their appointments and requests"]
    OwnedIds --> Load["AppointmentDataSource.getAllByIds upcoming ids - plain read with services, after every lock"]
    Load --> Split{"Split the upcoming appointments - is the user the client?"}
    Split -- "yes, the client side" --> Booked[Booked: to cancel; the ones with another employee are announced to that employee]
    Split -- "no, the business side" --> Served{"Is the business one they own?"}
    Served -- yes --> ToCancel[To cancel, clients told]
    Served -- no --> ToKeep[To keep without employee, with the assigned requests outside owned businesses]
    ToKeep --> Grants["AppointmentPermissionDataSource.getUserIdsAllowedToUpdate businesses with kept rows - SELECT userId by business_id, can_update true, suspended false"]
    Booked --> Each
    ToCancel --> Each
    Grants --> Each
    Each{"For each business of an announced appointment, a cancelled one or a kept appointment or request - AppointmentSubscriptionDataSource.getBusinessSnapshot businessId"}
    Each -- missing --> Log[Log error, no event for that business]
    Each -- found --> CancelBooked
    Log --> CancelBooked
    subgraph ClientWrites [Client side writes]
    CancelBooked["AppointmentDataSource.cancelAll booked ids, reason 'User deleted their account' - CANCELLED, resolvedAt = now, returns each status change"]
    CancelBooked --> AnonClient["AppointmentDataSource.anonymizeClientUser userId - client_name_encrypted, client_phone_encrypted, client_email_encrypted, note_encrypted, client_note_encrypted, client_name_index and client_user_id set to NULL, read with an empty name and erased set, cancellation and price adjustment reasons kept"]
    AnonClient --> Uncount["ClientAppointmentStatsDataSource.recordAll those status changes - each cancelled appointment taken off its client's client_appointment_stats"]
    Uncount --> DelStats["ClientAppointmentStatsDataSource.deleteForClients the client ids of their appointments - DELETE client_appointment_stats rows by client_id"]
    DelStats --> Unlink["AppointmentDataSource.unlinkInitiator userId - initiator_user_id match set to the nil UUID"]
    Unlink --> DelReq["AppointmentRequestDataSource.deleteForClientUser userId - deletes rows where client_user_id matches, sets initiator_user_id to the nil UUID on requests they only booked"]
    DelReq --> DelSaved["SavedBusinessDataSource.deleteForUser userId - DELETE saved_business rows by user_id"]
    end
    DelSaved --> CancelServed
    subgraph BusinessWrites [Business side writes]
    CancelServed["AppointmentDataSource.cancelAll ids in businesses they own, reason 'Employee deleted their account', then ClientAppointmentStatsDataSource.recordAll those status changes"]
    CancelServed --> MarkKept["AppointmentDataSource.markEmployeeRemoved kept ids and AppointmentRequestDataSource.markEmployeeRemoved kept request ids - employee_removed_at = now"]
    MarkKept --> DelAnswered["AppointmentRequestDataSource.deleteAnsweredAssignedTo userId - deletes rows where employee_user_id matches and the status is not PENDING"]
    DelAnswered --> DelPerm[AppointmentPermissionDataSource.deleteForUser userId]
    DelPerm --> Owned["AppointmentSubscriptionDataSource.detachBusinesses owned business ids - DELETE business_has_appointments, everything under it by ON DELETE CASCADE"]
    end
    Owned --> Send
    subgraph ClientEvents [Client side events]
    Send["eventProducer.send AppointmentEvent.CancelledForDeletedClient per announced appointment with a known business - employeeUserId from to timeZone businessName"]
    Send --> Resolve["eventProducer.send AppointmentEvent.RequestResolved for each pending request the user made with another employee - the user's own devices go with the account"]
    end
    Resolve --> HasAccount
    subgraph BusinessEvents [Business side events]
    HasAccount{"For each appointment cancelled in an owned business with a known business - client.userId set?"}
    HasAccount -- yes --> SendClient["eventProducer.send AppointmentEvent.Cancelled clientUserId reason 'Employee deleted their account' reasonKind EMPLOYEE_DELETED"]
    HasAccount -- no --> Left
    SendClient --> Left
    Left["eventProducer.send AppointmentEvent.LeftWithoutEmployee per business with kept rows and per recipient - owner and users allowed to update, minus the user, with appointmentCount and requestCount"]
    end
    Left --> Shred
    Shred["SubjectKeys.shredAll userId, the client ids of their appointments and requests, and the clients of the dropped businesses - the employee name on the appointments they worked becomes unreadable, read with an empty name and erased set"]
    Shred --> Processed([markProcessed - kept 1 hour])
    Shred -- any step throws, rolled back --> Release[Release the claim] --> Dlt["Retried through auth.user_deleted_appointments_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```

**Consumed by:** `AppointmentEvent.CancelledForDeletedClient` → [notifications: tell the employee](../notifications/on-appointment-cancelled-for-deleted-client.md); `AppointmentEvent.Cancelled` → [notifications: tell the client](../notifications/on-appointment-cancelled.md); `AppointmentEvent.LeftWithoutEmployee` → [notifications: tell the owner and the appointment managers](../notifications/on-appointment-left-without-employee.md); `AppointmentEvent.RequestResolved` → [notifications: data-only push to the employee](../notifications/on-appointment-request-resolved.md).
