# React to client deletion

Kafka topic `BusinessEvent.ClientDeleted` → `AppointmentEventHandler` → `DeleteClientAppointmentData`

Produced by [Delete client](../business/delete-client.md) and by the
[`business-deleteInactiveClients` job](../scheduled-jobs.md), which deletes
clients inactive for longer than the business's retention period, and, after a
backup restore, by the [`business-reapplyErasures` job](../scheduled-jobs.md). Erases one client
from one business's appointments, in one transaction, matched by
`business_id` and `client_id` (the business's client row id, indexed on both
tables). Nothing changes at other businesses, and a client with an account
keeps their account.

- Their upcoming scheduled appointments are cancelled with the reason
  "Client was removed by the business", freeing the slots. A client with an
  account gets `AppointmentEvent.Cancelled` with that reason for each one.
  The business's employees are not notified, since the business removed the
  client itself.
- Every appointment of theirs at the business then has its encrypted
  client name, phone, email, note and client note, the name's blind index
  `client_name_index` and `client_user_id` set to NULL, and the client's key
  is shredded; it reads with an empty name and `erased` set. The rows, their
  `client_id` and the history stay for the business.
- Their requests at the business are deleted.

Recording the client in `deleted_client` (`INSERT IGNORE`, client id,
business id and the time of the first deletion) comes first, then
cancelling, which is the only locking read on appointments. The record
closes two races, because this event has no order relative to the others:

- [React to a client getting an account](on-client-linked.md) can arrive
  after this one, for a link business made before the delete. It reads
  `deleted_client` first and erases the rows it just moved and linked.
- A booking that read the client's details from business before the delete
  can reach appointments after it. Both booking paths read `deleted_client`
  (`LOCK IN SHARE MODE`) and reject the booking with
  `Error.OperationNotAllowed`.

The shared lock makes a deletion and a link or booking wait for each other
in either order (`DeletedClientLockMariaDbTest`).

```mermaid
flowchart TD
    Start([Consume BusinessEvent.ClientDeleted]) --> Claim{"IdempotentDelivery.claim event:appointments:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Tx[[Begin transaction]]
    Tx --> Mark["DeletedClientDataSource.markDeleted businessId clientId - INSERT IGNORE into deleted_client"]
    Mark --> Upcoming["AppointmentDataSource.getUpcomingIdsOfClientForUpdate businessId clientId now - SELECT id FOR UPDATE, SCHEDULED and date_start after now"]
    Upcoming --> Pending["AppointmentRequestDataSource.getPendingOfClientForUpdate businessId clientId - SELECT id, employee_user_id FOR UPDATE, PENDING"]
    Pending --> Load["AppointmentDataSource.getAllByIds upcoming ids - plain read with services, after the lock; no query when there are none"]
    Load --> Any{any upcoming appointment whose client has an account?}
    Any -- No --> Cancel
    Any -- Yes --> Snapshot{"AppointmentSubscriptionDataSource.getBusinessSnapshot businessId"}
    Snapshot -- missing --> Log[Log error, nobody notified] --> Cancel
    Snapshot -- found --> Cancel
    Cancel["AppointmentDataSource.cancelAll upcoming ids 'Client was removed by the business' - one UPDATE to CANCELLED, resolvedAt = now"]
    Cancel --> Anon["AppointmentDataSource.anonymizeClient businessId clientId - client_name_encrypted, client_phone_encrypted, client_email_encrypted, note_encrypted, client_note_encrypted, client_name_index and client_user_id set to NULL, read with an empty name and erased set, cancellation and price adjustment reasons kept"]
    Anon --> DelStats["ClientAppointmentStatsDataSource.deleteForClient businessId clientId - the client's client_appointment_stats row deleted, the cancellations are not recorded first"]
    DelStats --> DelReq["AppointmentRequestDataSource.deleteForClient businessId clientId"]
    DelReq --> Known{business snapshot found?}
    Known -- No --> Resolve
    Known -- Yes --> Each[For each cancelled appointment]
    Each --> ToClient{client has an account?}
    ToClient -- Yes --> SendClient["eventProducer.send AppointmentEvent.Cancelled clientUserId ... reason 'Client was removed by the business' reasonKind CLIENT_REMOVED"]
    ToClient -- No --> Resolve
    SendClient --> Resolve
    Resolve["eventProducer.send AppointmentEvent.RequestResolved for each pending request deleted"] --> Shred
    Shred["SubjectKeys.shred clientId - last"] --> Processed([markProcessed - kept 1 hour])
    Shred -- any step throws, rolled back --> Release[Release the claim] --> Dlt["Retried through business.client_deleted_appointments_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```

**Consumed by:**
- `AppointmentEvent.Cancelled` → [notifications: tell the client](../notifications/on-appointment-cancelled.md).
- `AppointmentEvent.RequestResolved` → [notifications: data-only push to the employee](../notifications/on-appointment-request-resolved.md).
