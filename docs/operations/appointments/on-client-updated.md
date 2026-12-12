# React to client details change

Kafka topic `BusinessEvent.ClientUpdated` → `AppointmentEventHandler` → `UpdateClientContact`

Says: the name, phone or email of client row `clientId` of the business
changed, and gives the new values with the time they changed
(`details.updatedAt`, the row's `details_updated_at` in business). The event
is sealed under the client's key in the outbox. Produced by:

- [Update client](../business/update-client.md), when staff change a
  detached client's name, last name, phone or email;
- [React to user profile update (business)](../business/on-user-updated.md),
  once per integrated client row of the user whose details the profile
  changed (rows that were a merge target get the details in their
  `ClientLinked` instead).

Appointments and requests keep a snapshot of the client (name, phone,
email, encrypted under the client's key) so they work without calling
business. This keeps it current: every appointment and request of
`business_id` + `client_id`, past ones included, gets the new name, phone
and email and a new `client_name_index`, so history search finds the new
name and no longer the old one. The note, the client's own note and
everything about the visit (time, employee, services, price, status) stay.
`client_user_id` is not touched: that is [ClientLinked](on-client-linked.md)'s.

Each row stores the time of the details it holds
(`client_details_updated_at`): a booking stores the booking context's
`clientDetailsUpdatedAt`, an approved request passes its own on, and this
handler and `ClientLinked` store the event's. A row is only updated when its
time is older or empty, so events handled out of order (a retry from the
DLT, `ClientLinked` and `ClientUpdated` on separate topics) never bring back
older details. The update is one statement per table, re-encrypting the
three fields once under the client's key.

An erased snapshot stays erased: rows whose encrypted name is NULL are
skipped, and a shredded client key makes `encryptor` return null, so
nothing is written. A client with no matching rows gets no key.

Like [ClientLinked](on-client-linked.md), this reads `deleted_user` (when
the client has an account) and `deleted_client` first under a shared lock,
and does nothing when either is found: an update racing `UserDeleted` or
`ClientDeleted` either commits before the erasure starts (which then erases
it) or waits for it and sees the tombstone.

```mermaid
flowchart TD
    Start([Consume BusinessEvent.ClientUpdated]) --> Claim{"IdempotentDelivery.claim event:appointments:topic:idempotencyKey"}
    Claim -- already processed --> Skip([Skip - SKIPPED_DUPLICATE])
    Claim -- held by another delivery --> Wait[Re-claim every second, up to the 1-minute claim TTL] --> Claim
    Claim -- claimed --> Tx[[Begin transaction]]
    Tx --> HasUser{client has an account?}
    HasUser -- Yes --> Deleted["DeletedUserDataSource.isDeletedForShare userId - LOCK IN SHARE MODE"]
    Deleted -- deleted --> Done
    Deleted -- not deleted --> ClientDeleted
    HasUser -- No --> ClientDeleted["DeletedClientDataSource.isDeletedForShare businessId clientId - LOCK IN SHARE MODE"]
    ClientDeleted -- deleted --> Done([Commit - nothing written])
    ClientDeleted -- not deleted --> Appointments["AppointmentDataSource.updateClientContact businessId clientId contact - lock rows not erased and stamped older or not at all FOR UPDATE; none: stop; SnapshotCipher.encryptContact under clientId's key, null when shredded; one UPDATE of name, phone, email, client_name_index, client_details_updated_at"]
    Appointments --> Requests["AppointmentRequestDataSource.updateClientContact businessId clientId contact - the same on appointment_request, no name index"]
    Requests --> Processed([markProcessed - kept 1 hour])
    Requests -- throws, rolled back --> Release[Release the claim]
    Appointments -- throws, rolled back --> Release
    Release --> Dlt["Retried through business.client_updated_appointments_dlt, up to 3 attempts"]
    Dlt -- every attempt failed --> Parked(["Saved to exhausted_event, sealed under the client's key - EventsExhausted alert, replayed on the next start or when replay_requested is set"])
```
