[← Database ER diagrams](README.md)

# Appointments service

Keeps its own denormalized copy of business identity (`business_has_appointments`,
populated from the business service via events) so booking logic never has to
cross a service boundary at read time. `APPOINTMENT`/`APPOINTMENT_REQUEST` also
denormalize employee, client and service line items (`employee_name_encrypted`,
`client_name_encrypted`/`client_phone_encrypted`/`client_email_encrypted`,
`service_name`/`price`/`duration`, …) the same
way, but these are populated by resolving the ids synchronously from the
business service at write time (`GetAppointmentBookingContext`, see
[create-appointment-request](../operations/appointments/create-appointment-request.md))
rather than replicated via events — the client only ever supplies the ids.
The same holds for the additional services of an `APPOINTMENT_PRICE_ADJUSTMENT`
(resolved through `GetServicesByIds` when an appointment is completed, see
[complete-appointment](../operations/appointments/complete-appointment.md)).
Both adjustment tables cascade-delete with their appointment.
The adjustment's services, when there are any, replace the booked ones as what
was provided; the appointment's own `APPOINTMENT_SERVICES` stay as booked.
`APPOINTMENT` carries its price in `base_price_unscaled` (the booked services)
and `final_price_unscaled` (the adjustment's price, else the base), with
`price_currency` and `price_scale`, so
`GET /api/appointments/analytics/{businessId}/days` adds up money without
joining the service rows. Every write that changes the services or the
adjustment sets them in the same transaction (create, approval, rescheduling,
`adjustPrice`, reopening); V16 backfilled them exactly from the service and
adjustment rows and made them NOT NULL. The covering index `appointment_analytics`
(`business_id, date_start, status, employee_id, date_end, final_price_unscaled,
base_price_unscaled, requested_at, resolved_at, createdAt`) serves the day
totals from the index alone, `appointment_request_created`
(`business_id, createdAt, employee_id`) the requests created per day, and
`appointment_request_expired` (`business_id, expired, resolved_at, employee_id`)
the requests the outdated-requests job cancelled per day.
The staff request routes return each pending request with the scheduled
appointments of the same employee within the booking gap, read for the whole
page in one query (`employee_id, date_end`).
`GET /api/appointments/analytics/{businessId}/visits` reads every client's
completed and no-show visits and the clients with an upcoming scheduled
appointment through the covering index `appointment_analytics_visits`
(`business_id, status, client_id, date_start, employee_id, final_price_unscaled,
client_user_id`), and through `appointment_analytics_employee_visits` (the same
columns after `employee_user_id`) for an employee's own visits; a sync from a
recent token reads only the last days through `appointment_business_id_date_start`,
starting earlier when an appointment that started before them still ends inside
the edit window, found through `appointment_business_id_date_end`
(`business_id, date_end, date_start, employee_user_id`). Merging clients moves
old rows to another client id, so a merge that moved any sets
`business_has_appointments.visits_rewritten_at`, and a token older than it gets
the full history again. Linking or erasing a client and deleting an account only
change `client_user_id` (the visit's account flag) on old rows; the app's copy
catches up at the weekly full sync.
`CLIENT_APPOINTMENT_STATS` holds each business client's appointment and no-show
counts so `GET /api/appointments/client-stats/{businessId}/{clientId}` reads one
row instead of counting the history. Every operation that inserts, re-statuses
or re-assigns an appointment adds the change to the row through
`ClientAppointmentStatsDataSource` in the same transaction, so it can't drift
from `APPOINTMENT`; V15 backfilled it from the existing appointments, skipping
clients with an erased appointment (`client_name_encrypted` NULL). Erasing a
client or deleting their account deletes the row (account deletion by
`client_id`, indexed), and a status change never creates one, so an erased
client gets no counts back.
`APPOINTMENT.reference` and `APPOINTMENT_REQUEST.reference` hold the booking
reference, a random seven-digit number unique within the business across both
tables: every booking draws it after the settings lock, checking both tables,
and an approved request passes its number to the appointment. Each table has a
unique index on `(business_id, reference)`, which also serves the lookup and the
history filters. V17 numbered the existing rows per business in random order
through a random permutation of 100000-999999 (temporary tables
`appointment_reference_backfill_key` and `appointment_reference_backfill`,
dropped at the end), giving an appointment the number of the approved request
whose `createdAt` equals its `requested_at`.

```mermaid
erDiagram
    BUSINESS_HAS_APPOINTMENTS ||--o{ APPOINTMENT : "hosts"
    BUSINESS_HAS_APPOINTMENTS ||--o{ APPOINTMENT_REQUEST : "hosts"
    BUSINESS_HAS_APPOINTMENTS ||--o{ APPOINTMENT_DAY_OFFS : "has"
    BUSINESS_HAS_APPOINTMENTS ||--o{ APPOINTMENT_EXTRA_WORK_DAY : "opens (cascade delete)"
    BUSINESS_HAS_APPOINTMENTS ||--|| APPOINTMENT_SETTINGS : "configures"
    BUSINESS_HAS_APPOINTMENTS ||--o{ WORKING_HOURS : "has"
    BUSINESS_HAS_APPOINTMENTS ||--o{ APPOINTMENT_PERMISSION_GRANTS : "grants"
    BUSINESS_HAS_APPOINTMENTS ||--o{ SAVED_BUSINESS : "saved by clients"
    BUSINESS_HAS_APPOINTMENTS ||--o{ CLIENT_APPOINTMENT_STATS : "counts per client"
    BUSINESS_HAS_APPOINTMENTS ||--o{ EMPLOYEE_DAY_SUMMARY_SENT : "day summaries sent"
    BUSINESS_HAS_APPOINTMENTS ||--o{ BUSINESS_DAY_SUMMARY_DONE : "days summarized"
    APPOINTMENT ||--o{ APPOINTMENT_REMINDER_SENT : "reminders sent"
    APPOINTMENT ||--o{ APPOINTMENT_SERVICES : "line items"
    APPOINTMENT ||--o| APPOINTMENT_PRICE_ADJUSTMENT : "checkout price"
    APPOINTMENT_PRICE_ADJUSTMENT ||--o{ APPOINTMENT_PRICE_ADJUSTMENT_SERVICES : "additional services"
    APPOINTMENT_REQUEST ||--o{ APPOINTMENT_REQUEST_SERVICES : "line items"

    BUSINESS_HAS_APPOINTMENTS {
        uuid id PK "= business.id (replicated)"
        bool enabled
        string name
        string address
        string time_zone
        byte working_days
        timestamp source_updated_at
        uuid owner_user_id "indexed, business.user_id, set on enable, kept by BusinessEvent.Updated"
        bool demo "default false; business.demo, set on enable or demo seeding, cleared by AuthEvent.DemoUpgraded or BusinessEvent.Updated, never set by an update; left out of the onboarding report"
        string currency "business.currency, set on enable or demo seeding, kept by BusinessEvent.Updated (an empty currencyCode keeps it); the AnalyticsDays currency"
        timestamp visits_rewritten_at "nullable; last time a client merge moved old appointments of the business to another client; an analytics visits token older than it gets the full history"
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT {
        uuid id PK
        uuid initiator_user_id "logical FK -> user.profile.id of whoever booked; non-unique index with business_id, date_start"
        uuid business_id FK
        uuid employee_id "logical FK -> business.employee.id; non-unique index with date_end (employee busy time: booking checks and free slots)"
        uuid employee_user_id "indexed; logical FK -> user.profile.id (employee's own userId); what account deletion finds the employee's rows by; kept after erasure"
        bytes employee_name_encrypted "nullable; under the employee_user_id key, NULL when erased"
        uuid client_id "logical FK -> business.client.id"
        uuid client_user_id "nullable, non-unique index with date_start (the client's own history pages); logical FK -> user.profile.id of the client's own account, empty for a client without one or once erased; who client notifications go to, and what account deletion erases by"
        bytes client_name_encrypted "nullable; under the client_id key, NULL when erased"
        bytes client_phone_encrypted "nullable; under the client_id key"
        bytes client_email_encrypted "nullable; under the client_id key"
        string client_name_index "nullable; keyed HMAC of the trimmed, lowercased client name, non-unique index with business_id (search); NULL when erased"
        timestamp client_details_updated_at "nullable; business's details_updated_at of the client name, phone and email this row holds; a ClientUpdated or ClientLinked replaces them only when newer; NULL for rows booked before 0.23.0 or moved by a merge onto a client with no stamped row"
        timestamp date_start "indexed after business_id, after employee_id, after client_id (history pages), after status (reminders) and in the analytics indexes"
        timestamp date_end
        bytes note_encrypted "nullable; under the client_id key, set whenever client_name_encrypted is"
        bytes client_note_encrypted "nullable; under the client_id key; the request's note, copied when the request becomes this appointment; NULL for instant appointments, rows before 0.21.0 and when erased"
        enum status "SCHEDULED 0, COMPLETED 1, CANCELLED 2, NO_SHOW 3, UNRESOLVED 4; stored as an integer"
        string cancellation_reason
        enum completed_by "nullable; SYSTEM (MarkAppointmentsCompleted job) or USER (CompleteAppointment); set only while status = COMPLETED"
        timestamp requested_at "nullable; the request's createdAt when the appointment was approved from a request, manually or automatically; NULL for staff-created appointments and rows before 0.23.0"
        timestamp resolved_at "nullable; set when status becomes CANCELLED, COMPLETED, NO_SHOW or UNRESOLVED, cleared by reopening; rows before 0.23.0 backfilled from updatedAt"
        string price_currency "currency of the booked services, the business currency"
        int price_scale "scale of both prices below"
        long base_price_unscaled "sum of the booked services (APPOINTMENT_SERVICES), rewritten whenever they change"
        long final_price_unscaled "the price adjustment's price when there is one, else base_price_unscaled; the analytics amounts"
        int reference "booking reference, seven digits 1000000-9999999, random; unique with business_id (appointment_business_reference) and never used by another appointment or request of the business when drawn; an appointment approved from a request keeps the request's reference; rows before 0.24.0 numbered by the V17 backfill"
        timestamp employee_removed_at "nullable; set when the employee's account is erased while the appointment is upcoming and SCHEDULED in a business they don't own, cleared when an update gives it another employee; such rows are never completed automatically and get no employee reminders"
        timestamp createdAt "insert time, exposed as Appointment.createdAt; kept by rescheduling"
        timestamp updatedAt
    }

    APPOINTMENT_SERVICES {
        uuid id PK
        uuid appointment_id FK
        uuid service_id "logical FK -> business.service.id"
        string service_name
        uuid service_group_id "logical FK -> business.service_group.id"
        string service_group_name "group name when booked; rows before 0.23.0 backfilled from a list in V16"
        string price_currency
        long price_unscaled
        int price_scale
        long duration_minutes
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_PRICE_ADJUSTMENT {
        uuid id PK
        uuid appointment_id FK,UK "at most one per appointment; replaced on every CompleteAppointment carrying an adjustment"
        string price_currency "must equal the appointment services currency"
        long price_unscaled "final charged price, replaces the price of the booked services; copied to appointment.final_price_unscaled"
        int price_scale
        string reason "nullable"
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_PRICE_ADJUSTMENT_SERVICES {
        uuid id PK
        uuid price_adjustment_id FK "unique with service_id"
        uuid service_id "logical FK -> business.service.id"
        string service_name
        uuid service_group_id "logical FK -> business.service_group.id"
        string service_group_name "group name when booked; rows before 0.23.0 backfilled from a list in V16"
        string price_currency
        long price_unscaled
        int price_scale
        long duration_minutes
        int count "how many times the service was added, default 1"
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_REQUEST {
        uuid id PK
        uuid initiator_user_id "logical FK -> user.profile.id of whoever booked; non-unique indexes with business_id, date_start and with date_start (the client's own request history pages)"
        uuid business_id FK
        uuid employee_id "logical FK -> business.employee.id"
        uuid employee_user_id "indexed; logical FK -> user.profile.id (employee's own userId); what account deletion finds the employee's rows by; kept after erasure"
        bytes employee_name_encrypted "nullable; under the employee_user_id key, NULL when erased"
        uuid client_id "logical FK -> business.client.id"
        uuid client_user_id "NOT NULL, indexed; logical FK -> user.profile.id of the client's own account, the user who booked the request (only a client books one, for themselves); who client notifications go to, and what account deletion deletes the request by"
        bytes client_name_encrypted "nullable; under the client_id key, NULL when erased"
        bytes client_phone_encrypted "nullable; under the client_id key"
        bytes client_email_encrypted "nullable; under the client_id key"
        timestamp date_start "indexed after business_id (request history pages); requests live at most 60 days past their slot, so client and employee filters need no index of their own"
        timestamp date_end "indexed; requests ended more than 60 days ago are deleted by appointments-deleteExpiredRequests"
        bytes note_encrypted "nullable; under the client_id key, set whenever client_name_encrypted is"
        timestamp client_details_updated_at "nullable; business's details_updated_at of the client name, phone and email this row holds; only newer ClientUpdated or ClientLinked details replace them"
        enum status "PENDING 0, APPROVED 1, DECLINED 2, CANCELLED 3; stored as an integer"
        string decline_reason
        timestamp resolved_at "nullable; set when status leaves PENDING (approved, declined, withdrawn or outdated); rows before 0.23.0 backfilled from updatedAt"
        boolean expired "true only when appointments-deleteOutdatedRequests cancelled the request because its slot passed unanswered; withdrawn ones stay false; rows before 0.23.0 backfilled as cancelled with resolved_at after date_end"
        timestamp employee_removed_at "nullable; set when the employee's account is erased while the request is PENDING for another client in a business they don't own, cleared when an update gives it another employee"
        timestamp edited_at "nullable; set when staff change the request's date, employee or services, by an edit or a bulk reassignment"
        int reference "booking reference, seven digits 1000000-9999999, random; unique with business_id (appointment_request_business_reference); passed to the appointment the request is approved into; rows before 0.24.0 numbered by the V17 backfill"
        timestamp createdAt "insert time, exposed as AppointmentRequest.createdAt"
        timestamp updatedAt
    }

    APPOINTMENT_REQUEST_SERVICES {
        uuid id PK
        uuid appointment_request_id FK
        uuid service_id "logical FK -> business.service.id"
        string service_name
        uuid service_group_id "logical FK -> business.service_group.id"
        string service_group_name "group name when booked; rows before 0.23.0 backfilled from a list in V16"
        string price_currency
        long price_unscaled
        int price_scale
        long duration_minutes
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_DAY_OFFS {
        uuid id PK
        uuid business_id FK
        date start_date
        date end_date
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_EXTRA_WORK_DAY {
        uuid id PK
        uuid business_id FK "indexed with date"
        date date "copy of the business's extra working day, one row per working range"
        time start_time
        time end_time
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_SETTINGS {
        uuid id PK
        uuid business_id FK,UK
        int in_between_break_in_minutes
        string appointment_note
        bool automatic_approval
        bool automatic_completion "default true; completes appointments after their business-local end day; unresolved expiry always runs"
        int max_pending_requests_per_client "nullable; operator override of the pending requests one user may hold at the business, NULL means 10"
        byte client_reminders "default 4 (24 hours); bit set of the client reminder offsets, 1 = 1 hour, 2 = 2 hours, 4 = 24 hours, 8 = 48 hours, at most two set, 0 = none"
        bool online_booking_paused "default false; while true clients can't send booking requests or look up free slots, staff bookings unaffected"
        int max_booking_days_ahead "default 730; 1..730, clients book at most this many days after today in the business time zone, staff bookings unaffected"
        int min_booking_notice_minutes "default 0; 0..10080 and at most max_booking_days_ahead days, an online booking starts at least this many minutes from now, staff bookings unaffected"
        timestamp createdAt
        timestamp updatedAt
    }

    WORKING_HOURS {
        uuid id PK
        uuid business_id FK
        byte day_of_week
        time start_time
        time end_time
        timestamp createdAt
        timestamp updatedAt
    }

    APPOINTMENT_PERMISSION_GRANTS {
        uuid id PK
        uuid userId "logical FK -> user.profile.id; UK with business_id"
        uuid business_id FK
        bool can_view
        bool can_update
        bool can_delete
        bool suspended "mirrors business employee.suspended_at; set = 403 on every check"
        timestamp source_updated_at "nullable; EmployeePermissionsChanged.occurredAt of the stored grant, an older event is ignored"
        timestamp createdAt
        timestamp updatedAt
    }

    SAVED_BUSINESS {
        uuid user_id PK "logical FK -> user.profile.id; deleted with the account"
        uuid business_id PK,FK "indexed; -> business_has_appointments.id, ON DELETE CASCADE"
        timestamp saved_at
    }

    CLIENT_APPOINTMENT_STATS {
        uuid business_id PK,FK "-> business_has_appointments.id, ON DELETE CASCADE"
        uuid client_id PK "logical FK -> business.client.id, indexed; deleted when the client is erased or their account deleted, merged clients' counts added to the surviving client"
        int appointment_count "the client's appointments in any status except CANCELLED"
        int no_show_count "the client's NO_SHOW appointments"
    }

    FEATURE_FLAG {
        string name PK "what the flag turns on, such as booking_subscription; rows are added only by migrations"
        bool enabled "false until an operator turns it on"
        bool visible_to_apps "true: returned by GET /api/appointments/flags; false: server only"
    }

    EXHAUSTED_EVENT {
        uuid id PK
        string original_topic
        string idempotency_key UK
        int attempt
        int delayed_attempts "retries already made from this table"
        timestamp next_attempt_at "nullable; when the replayer retries it, null once given up"
        blob payload
        bool replay_requested
        bool personal_data_encrypted "payload sealed under a person's key"
        timestamp createdAt
        timestamp updatedAt
        timestamp taken_until "nullable; the replayer handling this event holds it until then"
        varchar trace "nullable; the trace the event belongs to"
    }

    OUTBOX_EVENT {
        long id PK "auto-increment; relay publishes in id order"
        string topic
        string partition_key "nullable"
        blob payload "ProtoBuf-encoded event, idempotency key included"
        timestamp createdAt
        bool personal_data_encrypted "payload sealed under a person's key"
        timestamp taken_until "nullable; the relay handling this event holds it until then"
        varchar trace "nullable; the trace the event belongs to"
    }

    DELETED_USER {
        uuid user_id PK "logical FK -> user.profile.id of a deleted account"
        timestamp deleted_at "rows older than 60 days are deleted by appointments-deleteExpiredTombstones"
    }

    DELETED_CLIENT {
        uuid client_id PK "logical FK -> business.client.id of a deleted client"
        uuid business_id "logical FK -> business.business.id"
        timestamp deleted_at "rows older than 60 days are deleted by appointments-deleteExpiredTombstones"
    }

    SUBJECT_KEY {
        uuid subject_id PK "the person the key encrypts for; in schema appointments_short_retention, not appointments"
        varbinary wrapped_key "nullable; 60 bytes, the AES-256 key wrapped by the vault master key; NULL in a tombstone"
        int master_key_version "nullable; NULL in a tombstone"
        timestamp created_at
        timestamp shredded_at "nullable; set when the key is shredded, the first time kept"
    }
    APPOINTMENT_REMINDER_SENT {
        uuid appointment_id PK,FK "ON DELETE CASCADE"
        string kind PK "CLIENT_ONE_HOUR, CLIENT_TWO_HOURS, CLIENT_ONE_DAY, CLIENT_TWO_DAYS or EMPLOYEE_BEFORE_APPOINTMENT"
        timestamp starts_at PK "the appointment's date_start when it was claimed, so a reschedule gets new reminders; indexed, deleted a day later by appointments-deleteSentReminders"
    }

    EMPLOYEE_DAY_SUMMARY_SENT {
        uuid employee_user_id PK "logical FK -> user.profile.id"
        uuid business_id PK,FK "indexed, ON DELETE CASCADE"
        date day PK "the business-local day summarized; indexed, deleted after a day by appointments-deleteSentReminders"
    }

    BUSINESS_DAY_SUMMARY_DONE {
        uuid business_id PK,FK "ON DELETE CASCADE"
        date day PK "the business-local day whose summaries went out; indexed, deleted after a day by appointments-deleteSentReminders"
        timestamp day_starts_at "start of that day in the business time zone; the business's schedule is not read again until then"
    }

    SHREDDED_SUBJECT {
        uuid subject_id PK "a person whose key in appointments_short_retention was shredded"
        timestamp shredded_at "the first shredding time"
    }
```

`SAVED_BUSINESS` lists the businesses a user saved to book again (`POST /api/appointments/businesses/{businessId}`, see [save-business](../operations/appointments/save-business.md)). Only a business that takes appointments can be saved, so every row references its `BUSINESS_HAS_APPOINTMENTS` copy and goes with it when the business is erased. A user saves at most 100 businesses, a soft cap: saves aren't serialized per user, so two at the same moment can end one over it. A repeated save is an `INSERT IGNORE` and keeps the first `saved_at`. Account deletion deletes the user's rows.

`APPOINTMENT_REMINDER_SENT` and `EMPLOYEE_DAY_SUMMARY_SENT` are the claims of the [`appointments-sendReminders` job](../operations/scheduled-jobs.md#appointment-reminders): one `INSERT IGNORE` on the primary key per reminder before its event is written, so a reminder is sent at most once whatever the number of instances or retries. `BUSINESS_DAY_SUMMARY_DONE` marks a business whose summaries for a day went out, written in the same transaction, so the job stops reading its schedule until that day starts. They hold ids and times only and live about a day.

`DELETED_USER` records every account whose deletion appointments has handled, the user id and the time only. `AuthEvent.UserDeleted` erases by `client_user_id`, but `BusinessEvent.ClientLinked`, which fills `client_user_id` in after the fact, can arrive after the deletion on its own topic. It reads this table first with a shared lock and erases the rows it links when the account is already gone (see [React to a client getting an account](../operations/appointments/on-client-linked.md)). Both booking paths read it the same way and reject a deleted account. A row is inserted once (`INSERT IGNORE`) and keeps the first deletion time.

`DELETED_CLIENT` does the same for clients a business deleted (`BusinessEvent.ClientDeleted`, which erases by `business_id` and `client_id`): `BusinessEvent.ClientLinked` reads it first and erases the rows it links when the client is already gone, and both booking paths reject a deleted client (see [React to client deletion](../operations/appointments/on-client-deleted.md)). Inserted once (`INSERT IGNORE`), keyed by the client id alone, since client ids are random across businesses.

`FEATURE_FLAG` holds one row per feature flag this service enforces, the same for everyone. A migration adds the row, turned off, and only `enabled` changes afterwards, with `bookkme flag set` or by hand on a self-hosted copy ([Feature flags](../configuration.md#feature-flags)). The value is read from the database each time, so a change applies without a restart. NocoDB can't read the table; `bookkme flag list` shows it.

`EXHAUSTED_EVENT` is not part of the appointments domain model — it's the shared DLT landing table (`library/outbox`, one instance per service schema) that `KafkaEventConsumer`/`EmbeddedEventConsumer` write to when an event exhausts its retry budget, so a failed event survives a process restart or crash instead of being lost. Every start, and every row an operator sets `replay_requested` on, is replayed through the consumer group's DLT topic by `ExhaustedEventReplayer`, which also exports the parked rows as the `events_exhausted` metric. See [Exhausted events](../exhausted-events.md).

`OUTBOX_EVENT` is not part of the appointments domain model either — it's the shared transactional outbox (`library/outbox`, one instance per service schema). `eventProducer.send` inserts the encoded event in the same transaction as the appointments write, so an event exists exactly when its write committed; `OutboxRelay` then locks the oldest rows (`SELECT … FOR UPDATE`), publishes them to Kafka (or the embedded transport in the monolith) and deletes them. Delivery is at-least-once, deduplicated by consumers through the event's idempotency key. See [Transactional outbox](../transactional-outbox.md).

`APPOINTMENT` and `APPOINTMENT_REQUEST` hold the client snapshot (name, phone, email) and the notes (`note`, and on an appointment also `client_note`) encrypted under the client's key (`*_encrypted`, keyed by `client_id`), and the employee name under the employee's user key (keyed by `employee_user_id`), so shredding a person's key leaves nothing of them readable in backups. A row reads an erased person with an empty name and `erased` set on the client or employee snapshot: its key is shredded, or erasure set the encrypted columns to NULL; a row whose key is missing reads with empty fields and `erased` unset and is reported through `personal_data_key_missing_total{source}`. Searching appointments matches the client's whole name through `client_name_index` (a keyed HMAC of the trimmed, lowercased name, so a part of the name finds nothing) or part of a service name, in SQL; nothing is decrypted except the returned page. Erasure clears the index with the encrypted columns. Moving a merged client's rows onto the kept client (`LinkClientUser`) re-encrypts them under the kept client's key before the merged keys are shredded. The client's name, phone and email are kept current on every row, past ones included: `BusinessEvent.ClientUpdated` and `ClientLinked` carry the new details and their time, and rows holding older ones (`client_details_updated_at`) take them, erased rows excepted. 0.19.0 dropped the plaintext columns that rows written before 0.18.0 had.

`SUBJECT_KEY` lives in its own schema, `appointments_short_retention`, created by the same migration: it holds one AES-GCM key per person whose fields this service encrypts, wrapped by the master key from the vault (`library/encryption`). Erasing a person replaces their key with a tombstone in the erasure's transaction (`wrapped_key` and `master_key_version` NULL, `shredded_at` set; written even for a person who never had a key, and never deleted), so their encrypted fields become unreadable in the live database at once, and in backups once the last key backup holding the key expires after 7 days. The tombstone stops a late write from creating a fresh key for the erased person: `encryptor` gives none and `isShredded` reports it. That is why the key schema is separate: it stays out of the binary log and the 30-day dump and gets its own short-lived backup. It holds keys only: the outbox and parked events stay in `appointments`, and any personal data they copy is encrypted under the person's key. No foreign keys; NocoDB can't read it.

`SHREDDED_SUBJECT` is the binlogged record of those tombstones, written in the same transaction (`INSERT IGNORE`, first time kept). The key schema is backed up only every 5 minutes, so a restore loads the newest key dump and then turns every key listed here back into a tombstone: a person erased after that key dump doesn't get their key back. Ids only, never deleted, like the tombstones; NocoDB can't read it.
